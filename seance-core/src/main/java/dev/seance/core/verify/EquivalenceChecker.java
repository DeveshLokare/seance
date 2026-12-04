package dev.seance.core.verify;

import dev.seance.core.ast.Program;
import dev.seance.core.parser.FrontEnd;
import dev.seance.core.semantic.Validator;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs the COBOL program through GnuCOBOL and the generated Java through a child JVM on the same generated
 * inputs, compares the outputs, and builds the {@link VerificationReport}. The caller holds a verification
 * permit; the COBOL and Java sources arrive separately.
 */
public final class EquivalenceChecker {

    static final int MAX_FAILURES = 5;
    private static final Duration DEFAULT_SHRINK_BUDGET = Duration.ofSeconds(5);
    private static final Logger LOG = LoggerFactory.getLogger(EquivalenceChecker.class);

    private final CobolPreparer cobol;
    private final JavaPreparer java;
    private final InputGenerator inputs;
    private final ProcessLauncher launcher;
    private final Supplier<Optional<String>> cobcVersion;
    private final Duration shrinkBudget;
    private final Consumer<VerificationContext> afterClose;

    public EquivalenceChecker(CobcRunner cobc, JavaRunner java, InputGenerator inputs) {
        this(cobc, java, inputs, DEFAULT_SHRINK_BUDGET);
    }

    /** With a given Shrink_Budget; the mutation property uses a zero budget. */
    EquivalenceChecker(CobcRunner cobc, JavaRunner java, InputGenerator inputs, Duration shrinkBudget) {
        this(cobc::prepare, java::prepare, inputs, cobc.launcher(), () -> cobc.status().version(), shrinkBudget);
    }

    /** With fake preparers, for tests. */
    EquivalenceChecker(CobolPreparer cobol, JavaPreparer java, InputGenerator inputs, ProcessLauncher launcher) {
        this(cobol, java, inputs, launcher, Optional::empty, DEFAULT_SHRINK_BUDGET);
    }

    EquivalenceChecker(CobolPreparer cobol, JavaPreparer java, InputGenerator inputs, ProcessLauncher launcher,
                       Supplier<Optional<String>> cobcVersion, Duration shrinkBudget) {
        this(cobol, java, inputs, launcher, cobcVersion, shrinkBudget, ctx -> { });
    }

    /** {@code afterClose} sees the context after its cleanup, so tests can check that nothing was left behind. */
    EquivalenceChecker(CobolPreparer cobol, JavaPreparer java, InputGenerator inputs, ProcessLauncher launcher,
                       Supplier<Optional<String>> cobcVersion, Duration shrinkBudget,
                       Consumer<VerificationContext> afterClose) {
        this.cobol = cobol;
        this.java = java;
        this.inputs = inputs;
        this.launcher = launcher;
        this.cobcVersion = cobcVersion;
        this.shrinkBudget = shrinkBudget;
        this.afterClose = afterClose;
    }

    /** What one verification has counted so far. */
    private static final class Tally {
        int executed;
        int matched;
        int mismatched;
        int inconclusive;
        int timedOutInputs;
        boolean stoppedEarly;
        TestInput firstMismatchInput;
        int firstMismatchIndex;
        Shrinker.Pair firstMismatchOutcomes;
        long cobolMillis;
        long javaMillis;
        final List<FailureDetail> failures = new ArrayList<>();
        final RunRecords records = new RunRecords();
    }

    private record Timed(Preparation preparation, long millis) {
    }

    public VerificationReport check(String cobolSource, String className, String javaSource, VerifyOptions options,
                                    long seed) {
        long start = System.nanoTime();
        VerificationContext ctx = VerificationContext.open(launcher);
        try {
            return run(ctx, cobolSource, className, javaSource, options, seed, start);
        } finally {
            ctx.close();
            afterClose.accept(ctx);
        }
    }

    private VerificationReport run(VerificationContext ctx, String cobolSource, String className, String javaSource,
                                   VerifyOptions options, long seed, long start) {
        // Compiles get their own limit, so a slow compile never counts against the per-run timeout.
        Duration compileTimeout = options.compileTimeout();
        Program program = new Validator().validate(new FrontEnd().parse(cobolSource));
        InputSchema schema = inputs.schema(program);
        List<TestInput> testInputs = inputs.generateAll(schema, seed, options.runs());

        Future<Timed> cobolFuture = ctx.io().submit(() -> {
            long t0 = System.nanoTime();
            Preparation p = cobol.prepare(cobolSource, ctx, compileTimeout);
            return new Timed(p, millisSince(t0));
        });
        Timed javaPrepared;
        long javaStart = System.nanoTime();
        try {
            javaPrepared = new Timed(java.prepare(className, javaSource, ctx, compileTimeout),
                    millisSince(javaStart));
        } catch (RuntimeException e) {
            cobolFuture.cancel(true);
            throw e;
        }
        Timed cobolPrepared;
        try {
            cobolPrepared = cobolFuture.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            closeIfReady(javaPrepared.preparation());
            return report(Verdict.INCONCLUSIVE, "Verification was interrupted.", options, new Tally(), seed,
                    timings(0, javaPrepared.millis(), new Tally(), 0, start), List.of(), Optional.empty());
        } catch (ExecutionException e) {
            closeIfReady(javaPrepared.preparation());
            throw rethrow(e);
        }
        Timings prepTimings = timings(cobolPrepared.millis(), javaPrepared.millis(), new Tally(), 0, start);

        // The outcomes are read in a fixed order, COBOL first, so the verdict does not depend on timing.
        switch (cobolPrepared.preparation()) {
            case Preparation.Rejected r -> {
                closeIfReady(javaPrepared.preparation());
                return report(Verdict.FAILED, r.message() + ".", options, new Tally(), seed, prepTimings,
                        List.of(), Optional.of(r.diagnostics()));
            }
            case Preparation.CompilerCrashed c -> {
                closeIfReady(javaPrepared.preparation());
                return report(Verdict.INCONCLUSIVE, "GnuCOBOL crashed while compiling the program (an internal compiler error), "
                        + "so its output could not be compared.", options, new Tally(), seed, prepTimings, List.of(),
                        Optional.of(c.diagnostics()));
            }
            case Preparation.TimedOut t -> {
                closeIfReady(javaPrepared.preparation());
                return report(Verdict.INCONCLUSIVE, "GnuCOBOL did not finish compiling within "
                        + seconds(compileTimeout) + " s.", options, new Tally(), seed, prepTimings, List.of(),
                        Optional.empty());
            }
            case Preparation.Unavailable u -> {
                closeIfReady(javaPrepared.preparation());
                return report(Verdict.UNAVAILABLE, u.message(), options, new Tally(), seed, prepTimings,
                        List.of(), Optional.empty());
            }
            case Preparation.Ready ready -> {
                // fall through to the Java side
            }
        }
        switch (javaPrepared.preparation()) {
            case Preparation.Unavailable u -> {
                closeIfReady(cobolPrepared.preparation());
                return report(Verdict.UNAVAILABLE, u.message(), options, new Tally(), seed, prepTimings,
                        List.of(), Optional.empty());
            }
            case Preparation.Rejected r -> {
                closeIfReady(cobolPrepared.preparation());
                return report(Verdict.FAILED, r.message() + ".", options, new Tally(), seed, prepTimings,
                        List.of(), Optional.of(r.diagnostics()));
            }
            case Preparation.CompilerCrashed c -> {
                closeIfReady(cobolPrepared.preparation());
                return report(Verdict.UNAVAILABLE, "The Java compiler crashed.", options, new Tally(), seed, prepTimings,
                        List.of(), Optional.of(c.diagnostics()));
            }
            case Preparation.TimedOut t -> {
                closeIfReady(cobolPrepared.preparation());
                return report(Verdict.UNAVAILABLE, "The Java compiler did not finish within "
                        + seconds(compileTimeout) + " s.", options, new Tally(), seed, prepTimings, List.of(),
                        Optional.empty());
            }
            case Preparation.Ready ready -> {
                // both sides are ready
            }
        }
        RunSession cobolSession = ((Preparation.Ready) cobolPrepared.preparation()).session();
        RunSession javaSession = ((Preparation.Ready) javaPrepared.preparation()).session();
        try {
            return compareRuns(ctx, cobolSession, javaSession, schema, testInputs, options, seed, start,
                    cobolPrepared.millis(), javaPrepared.millis());
        } finally {
            javaSession.close();
            cobolSession.close();
        }
    }

    private VerificationReport compareRuns(VerificationContext ctx, RunSession cobolSession, RunSession javaSession,
                                           InputSchema schema, List<TestInput> testInputs, VerifyOptions options,
                                           long seed, long start, long cobcCompileMillis, long javaCompileMillis) {
        Duration timeout = options.perRunTimeout();
        Tally tally = new Tally();
        for (int k = 0; k < testInputs.size() && !tally.stoppedEarly; k++) {
            TestInput input = testInputs.get(k);
            Shrinker.Pair outcomes;
            long cobolBefore;
            long javaBefore;
            synchronized (tally) {
                cobolBefore = tally.cobolMillis;
                javaBefore = tally.javaMillis;
            }
            try {
                outcomes = runBoth(ctx, cobolSession, javaSession, input, timeout, tally);
            } catch (HarnessUnavailableException e) {
                return unavailable(e, options, tally, seed, start, cobcCompileMillis, javaCompileMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return report(Verdict.INCONCLUSIVE, "Verification was interrupted.", options, tally, seed,
                        timings(cobcCompileMillis, javaCompileMillis, tally, 0, start), tally.failures,
                        Optional.empty());
            }
            long cobolMillis;
            long javaMillis;
            synchronized (tally) {
                cobolMillis = tally.cobolMillis - cobolBefore;
                javaMillis = tally.javaMillis - javaBefore;
            }
            record(tally, k, input, outcomes, cobolMillis, javaMillis);
        }
        Verdict verdict = Verdicts.of(options.runs(), tally.executed, tally.mismatched, tally.inconclusive);
        FailureDetail first = tally.failures.isEmpty() ? null : tally.failures.get(0);
        String message = Verdicts.message(verdict, options.runs(), tally.executed, tally.mismatched,
                tally.inconclusive, tally.stoppedEarly, first);

        long shrinkStart = System.nanoTime();
        Optional<ShrunkFailure> shrunk = Optional.empty();
        if (tally.firstMismatchInput != null) {
            shrunk = shrink(ctx, cobolSession, javaSession, schema, tally, options);
        }
        long shrinkMillis = millisSince(shrinkStart);
        LOG.info("verification {}: {} of {} runs, seed {}", verdict, tally.executed, options.runs(), seed);
        return new VerificationReport(verdict, message, options.runs(), tally.executed, tally.matched,
                tally.mismatched, tally.inconclusive, seed, cobcVersion.get(),
                timings(cobcCompileMillis, javaCompileMillis, tally, shrinkMillis, start), tally.failures, shrunk,
                Optional.empty(), tally.records.list());
    }

    /** Runs one input on both sides at the same time: COBOL on the I/O pool, Java on the calling thread. */
    private Shrinker.Pair runBoth(VerificationContext ctx, RunSession cobolSession, RunSession javaSession,
                                  TestInput input, Duration timeout, Tally tally) throws InterruptedException {
        Future<RunOutcome> cobolRun = ctx.io().submit(() -> {
            long t0 = System.nanoTime();
            try {
                return cobolSession.run(input, timeout);
            } finally {
                synchronized (tally) {
                    tally.cobolMillis += millisSince(t0);
                }
            }
        });
        try {
            long t0 = System.nanoTime();
            RunOutcome javaOutcome;
            try {
                javaOutcome = javaSession.run(input, timeout);
            } finally {
                synchronized (tally) {
                    tally.javaMillis += millisSince(t0);
                }
            }
            return new Shrinker.Pair(cobolRun.get(), javaOutcome);
        } catch (HarnessUnavailableException e) {
            cobolRun.cancel(true);
            throw e;
        } catch (InterruptedException e) {
            cobolRun.cancel(true);
            throw e;
        } catch (ExecutionException e) {
            if (e.getCause() instanceof HarnessUnavailableException unavailable) {
                throw unavailable;
            }
            throw rethrow(e);
        }
    }

    /** Shrinks the first MISMATCH with the open sessions, under the same permit and the same limits. */
    private Optional<ShrunkFailure> shrink(VerificationContext ctx, RunSession cobolSession, RunSession javaSession,
                                           InputSchema schema, Tally tally, VerifyOptions options) {
        Duration full = options.perRunTimeout();
        Shrinker shrinker = new Shrinker(schema, shrinkBudget, full);
        Tally scratch = new Tally();
        Shrinker.BothRunner runBoth = (input, timeout) -> {
            try {
                Shrinker.Pair pair = runBoth(ctx, cobolSession, javaSession, input, timeout, scratch);
                boolean cutByBudget = timeout.compareTo(full) < 0
                        && (pair.cobol().kind() == OutcomeKind.TIMEOUT || pair.java().kind() == OutcomeKind.TIMEOUT);
                return cutByBudget ? Optional.empty() : Optional.of(pair);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new HarnessUnavailableException("interrupted while shrinking", e);
            }
        };
        Shrinker.ShrinkResult result;
        try {
            result = shrinker.shrink(tally.firstMismatchInput, runBoth);
        } catch (HarnessUnavailableException e) {
            LOG.debug("shrinking stopped: {}", e.getMessage());
            return Optional.empty();
        }
        Shrinker.Pair outcomes = result.outcomes().orElse(tally.firstMismatchOutcomes);
        FailureDetail detail = detail(tally.firstMismatchIndex, result.best(), outcomes.cobol(), outcomes.java(),
                RunComparator.compare(outcomes.cobol(), outcomes.java()));
        return Optional.of(new ShrunkFailure(detail, result.candidatesTried(), result.candidatesAccepted(),
                result.budgetExhausted()));
    }

    private static void record(Tally tally, int index, TestInput input, Shrinker.Pair outcomes, long cobolMillis,
                               long javaMillis) {
        RunOutcome cobolOutcome = outcomes.cobol();
        RunOutcome javaOutcome = outcomes.java();
        RunComparison comparison = RunComparator.compare(cobolOutcome, javaOutcome);
        tally.executed++;
        tally.records.add(index, input, cobolOutcome, javaOutcome, comparison, cobolMillis, javaMillis);
        switch (comparison.kind()) {
            case MATCH -> tally.matched++;
            case INCONCLUSIVE -> tally.inconclusive++;
            case MISMATCH -> {
                tally.mismatched++;
                if (tally.failures.size() < MAX_FAILURES) {
                    tally.failures.add(detail(index, input, cobolOutcome, javaOutcome, comparison));
                }
                if (tally.firstMismatchInput == null) {
                    tally.firstMismatchInput = input;
                    tally.firstMismatchIndex = index;
                    tally.firstMismatchOutcomes = outcomes;
                }
            }
        }
        if (cobolOutcome.kind() == OutcomeKind.TIMEOUT || javaOutcome.kind() == OutcomeKind.TIMEOUT) {
            tally.timedOutInputs++;
            if (tally.timedOutInputs >= Verdicts.TIMEOUT_STOP) {
                tally.stoppedEarly = true;
            }
        }
    }

    static FailureDetail detail(int index, TestInput input, RunOutcome cobolOutcome, RunOutcome javaOutcome,
                                RunComparison comparison) {
        return new FailureDetail(index + 1, input.lines(), RunComparator.normalize(cobolOutcome.stdout()),
                RunComparator.normalize(javaOutcome.stdout()), cobolOutcome.kind(), javaOutcome.kind(),
                comparison.firstDifferenceLine());
    }

    private VerificationReport unavailable(HarnessUnavailableException e, VerifyOptions options, Tally tally,
                                           long seed, long start, long cobcCompileMillis, long javaCompileMillis) {
        String message = e.getMessage();
        message = Character.toUpperCase(message.charAt(0)) + message.substring(1) + ".";
        return report(Verdict.UNAVAILABLE, message, options, tally, seed,
                timings(cobcCompileMillis, javaCompileMillis, tally, 0, start), tally.failures, Optional.empty());
    }

    private VerificationReport report(Verdict verdict, String message, VerifyOptions options, Tally tally,
                                      long seed, Timings timings, List<FailureDetail> failures,
                                      Optional<String> diagnostics) {
        return new VerificationReport(verdict, message, options.runs(), tally.executed, tally.matched,
                tally.mismatched, tally.inconclusive, seed, cobcVersion.get(), timings, failures,
                Optional.empty(), diagnostics, tally.records.list());
    }

    private static Timings timings(long cobcCompile, long javaCompile, Tally tally, long shrink, long startNanos) {
        return new Timings(cobcCompile, javaCompile, tally.cobolMillis, tally.javaMillis, shrink,
                millisSince(startNanos));
    }

    /** Whole seconds, rounded up, so a sub-second limit never reads as "0 s". */
    private static long seconds(Duration d) {
        return (d.toMillis() + 999) / 1000;
    }

    private static long millisSince(long nanos) {
        return (System.nanoTime() - nanos) / 1_000_000;
    }

    private static void closeIfReady(Preparation preparation) {
        if (preparation instanceof Preparation.Ready ready) {
            ready.session().close();
        }
    }

    private static RuntimeException rethrow(ExecutionException e) {
        Throwable cause = e.getCause();
        if (cause instanceof RuntimeException re) {
            return re;
        }
        if (cause instanceof Error error) {
            throw error;
        }
        return new IllegalStateException(cause);
    }
}
