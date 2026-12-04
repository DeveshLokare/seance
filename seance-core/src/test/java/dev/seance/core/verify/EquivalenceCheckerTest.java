package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.CobcAvailability;
import dev.seance.core.Seance;
import dev.seance.core.TranslationResult;
import dev.seance.core.RepoPaths;
import dev.seance.runtime.CobolNumeric;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class EquivalenceCheckerTest {

    private static final String COBOL = String.join("\n",
            "       IDENTIFICATION DIVISION.",
            "       PROGRAM-ID. ECHO.",
            "       DATA DIVISION.",
            "       WORKING-STORAGE SECTION.",
            "       77 N PIC 9(3).",
            "       PROCEDURE DIVISION.",
            "           ACCEPT N.",
            "           DISPLAY N.",
            "           STOP RUN.") + "\n";

    private static final VerifyOptions OPTIONS = VerifyOptions.defaults().withSeed(1L);

    /** A session whose answers come from a function; records closing. */
    private static final class FakeSession implements RunSession {
        final Function<TestInput, RunOutcome> answer;
        final List<TestInput> seen = new CopyOnWriteArrayList<>();
        volatile boolean closed;

        FakeSession(Function<TestInput, RunOutcome> answer) {
            this.answer = answer;
        }

        @Override
        public RunOutcome run(TestInput input, Duration timeout) {
            seen.add(input);
            return answer.apply(input);
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    private static RunOutcome ok(String out) {
        return new RunOutcome(OutcomeKind.COMPLETED, out);
    }

    private static EquivalenceChecker checker(Preparation cobol, Preparation java) {
        return new EquivalenceChecker((src, ctx, t) -> cobol, (cls, src, ctx, t) -> java, new InputGenerator(),
                new ProcessLauncher(), () -> Optional.of("cobc (GnuCOBOL) 3.2.0"), Duration.ZERO);
    }

    private static VerificationReport check(Preparation cobol, Preparation java) {
        return checker(cobol, java).check(COBOL, "Echo", "ignored", OPTIONS, 1L);
    }

    @Test
    void identicalOutputsPass() {
        FakeSession a = new FakeSession(i -> ok("x\n"));
        FakeSession b = new FakeSession(i -> ok("x\n"));
        VerificationReport r = check(new Preparation.Ready(a), new Preparation.Ready(b));
        assertThat(r.verdict()).isEqualTo(Verdict.PASSED);
        assertThat(r.message()).isEqualTo("All 100 runs matched GnuCOBOL.");
        assertThat(r.runsRequested()).isEqualTo(100);
        assertThat(r.runsExecuted()).isEqualTo(100);
        assertThat(r.runsMatched()).isEqualTo(100);
        assertThat(r.seed()).isEqualTo(1L);
        assertThat(r.cobcVersion()).contains("cobc (GnuCOBOL) 3.2.0");
        assertThat(a.closed).isTrue();
        assertThat(b.closed).isTrue();
        assertThat(a.seen).isEqualTo(b.seen).hasSize(100);
    }

    @Test
    void mismatchesFailWithTheFirstFiveDetails() {
        AtomicInteger n = new AtomicInteger();
        FakeSession cobol = new FakeSession(i -> ok("same\n"));
        FakeSession java = new FakeSession(i -> ok(n.incrementAndGet() % 10 == 0 ? "other\n" : "same\n"));
        VerificationReport r = check(new Preparation.Ready(cobol), new Preparation.Ready(java));
        assertThat(r.verdict()).isEqualTo(Verdict.FAILED);
        assertThat(r.runsMismatched()).isEqualTo(10);
        assertThat(r.runsMatched()).isEqualTo(90);
        assertThat(r.runsExecuted()).isEqualTo(100);
        assertThat(r.failures()).hasSize(5);
        assertThat(r.failures().stream().map(FailureDetail::run).toList()).containsExactly(10, 20, 30, 40, 50);
        FailureDetail first = r.failures().get(0);
        assertThat(first.expected()).isEqualTo("same\n");
        assertThat(first.actual()).isEqualTo("other\n");
        assertThat(first.firstDifferenceLine()).isEqualTo(OptionalInt.of(1));
        assertThat(first.input()).hasSize(1);
        assertThat(r.message()).isEqualTo("10 of 100 runs differ from GnuCOBOL. First difference: run 10, line 1.");
    }

    @Test
    void equalOutputWithDifferentKindsNamesTheKinds() {
        FakeSession cobol = new FakeSession(i -> ok("x\n"));
        FakeSession java = new FakeSession(i -> new RunOutcome(OutcomeKind.CRASHED, "x\n"));
        VerificationReport r = check(new Preparation.Ready(cobol), new Preparation.Ready(java));
        assertThat(r.verdict()).isEqualTo(Verdict.FAILED);
        assertThat(r.message()).contains("First difference: run 1: outcome COMPLETED vs CRASHED.");
    }

    @Test
    void crlfFromCobolStillMatches() {
        FakeSession cobol = new FakeSession(i -> ok("x\r\n"));
        FakeSession java = new FakeSession(i -> ok("x\n"));
        assertThat(check(new Preparation.Ready(cobol), new Preparation.Ready(java)).verdict())
                .isEqualTo(Verdict.PASSED);
    }

    @Test
    void cobolRejectedFailsWithDiagnosticsAndNoRuns() {
        FakeSession java = new FakeSession(i -> ok(""));
        VerificationReport r = check(new Preparation.Rejected("GnuCOBOL rejected the program", "prog.cbl: error"),
                new Preparation.Ready(java));
        assertThat(r.verdict()).isEqualTo(Verdict.FAILED);
        assertThat(r.message()).contains("GnuCOBOL rejected the program");
        assertThat(r.diagnostics()).contains("prog.cbl: error");
        assertThat(r.runsExecuted()).isZero();
        assertThat(java.seen).isEmpty();
        assertThat(java.closed).isTrue();
    }

    @Test
    void cobolCompileTimeoutIsInconclusive() {
        VerificationReport r = check(new Preparation.TimedOut(), new Preparation.Ready(new FakeSession(i -> ok(""))));
        assertThat(r.verdict()).isEqualTo(Verdict.INCONCLUSIVE);
        assertThat(r.message()).contains("GnuCOBOL did not finish compiling within 30 s");
    }

    @Test
    void javaCompileTimeoutIsUnavailableAndNamesTheCompileTimeout() {
        VerificationReport r = checker(new Preparation.Ready(new FakeSession(i -> ok(""))), new Preparation.TimedOut())
                .check(COBOL, "Echo", "ignored", OPTIONS.withCompileTimeout(Duration.ofSeconds(12)), 1L);
        assertThat(r.verdict()).isEqualTo(Verdict.UNAVAILABLE);
        assertThat(r.message()).isEqualTo("The Java compiler did not finish within 12 s.");
    }

    /**
     * Regression (CI flake, 2026-12-04): compiles used the 5 s per-run timeout, so a slow compile on a busy machine
     * counted against the limit meant for one run. Compiles now get the separate compile timeout.
     */
    @Test
    void compilersGetTheCompileTimeoutAndRunsGetThePerRunTimeout() {
        List<Duration> cobolCompile = new CopyOnWriteArrayList<>();
        List<Duration> javaCompile = new CopyOnWriteArrayList<>();
        List<Duration> runs = new CopyOnWriteArrayList<>();
        RunSession session = new RunSession() {
            @Override
            public RunOutcome run(TestInput input, Duration timeout) {
                runs.add(timeout);
                return ok("x\n");
            }

            @Override
            public void close() {
            }
        };
        EquivalenceChecker checker = new EquivalenceChecker((src, ctx, t) -> {
            cobolCompile.add(t);
            return new Preparation.Ready(session);
        }, (cls, src, ctx, t) -> {
            javaCompile.add(t);
            return new Preparation.Ready(session);
        }, new InputGenerator(), new ProcessLauncher(), Optional::empty, Duration.ZERO);

        VerificationReport defaults = checker.check(COBOL, "Echo", "ignored", OPTIONS.withRuns(3), 1L);
        assertThat(defaults.verdict()).isEqualTo(Verdict.PASSED);
        assertThat(cobolCompile).containsExactly(Duration.ofSeconds(30));
        assertThat(javaCompile).containsExactly(Duration.ofSeconds(30));
        assertThat(runs).hasSize(6).containsOnly(Duration.ofSeconds(5));

        cobolCompile.clear();
        javaCompile.clear();
        runs.clear();
        VerifyOptions custom = OPTIONS.withRuns(2).withCompileTimeout(Duration.ofSeconds(90))
                .withPerRunTimeout(Duration.ofSeconds(2));
        checker.check(COBOL, "Echo", "ignored", custom, 1L);
        assertThat(cobolCompile).containsExactly(Duration.ofSeconds(90));
        assertThat(javaCompile).containsExactly(Duration.ofSeconds(90));
        assertThat(runs).hasSize(4).containsOnly(Duration.ofSeconds(2));
    }

    @Test
    void cobolUnavailableIsReportedWithItsMessage() {
        VerificationReport r = check(new Preparation.Unavailable("GnuCOBOL not available: nope"),
                new Preparation.Ready(new FakeSession(i -> ok(""))));
        assertThat(r.verdict()).isEqualTo(Verdict.UNAVAILABLE);
        assertThat(r.message()).isEqualTo("GnuCOBOL not available: nope");
    }

    @Test
    void javaProblemsAreReportedAfterTheCobolOnes() {
        FakeSession cobol = new FakeSession(i -> ok(""));
        VerificationReport unavailable = check(new Preparation.Ready(cobol),
                new Preparation.Unavailable("A JDK is required to verify (javax.tools.JavaCompiler is unavailable)"));
        assertThat(unavailable.verdict()).isEqualTo(Verdict.UNAVAILABLE);
        assertThat(unavailable.message()).startsWith("A JDK is required");
        assertThat(cobol.closed).isTrue();

        VerificationReport rejected = check(new Preparation.Ready(new FakeSession(i -> ok(""))),
                new Preparation.Rejected("The generated Java did not compile", "3:5 cannot find symbol"));
        assertThat(rejected.verdict()).isEqualTo(Verdict.FAILED);
        assertThat(rejected.message()).contains("The generated Java did not compile");
        assertThat(rejected.diagnostics()).contains("3:5 cannot find symbol");

        // When both fail, the COBOL side decides.
        VerificationReport both = check(new Preparation.Rejected("GnuCOBOL rejected the program", "d"),
                new Preparation.Unavailable("A JDK is required"));
        assertThat(both.verdict()).isEqualTo(Verdict.FAILED);
    }

    @Test
    void threeTimedOutInputsStopTheVerification() {
        FakeSession cobol = new FakeSession(i -> new RunOutcome(OutcomeKind.TIMEOUT, ""));
        FakeSession java = new FakeSession(i -> new RunOutcome(OutcomeKind.TIMEOUT, ""));
        VerificationReport r = check(new Preparation.Ready(cobol), new Preparation.Ready(java));
        assertThat(r.verdict()).isEqualTo(Verdict.INCONCLUSIVE);
        assertThat(r.runsExecuted()).isEqualTo(3);
        assertThat(r.runsInconclusive()).isEqualTo(3);
        assertThat(r.message()).contains("Verification stopped after 3 timed-out runs; 3 of 100 runs executed.");
        assertThat(cobol.seen).hasSize(3);
    }

    @Test
    void aHarnessFailureMidRunGivesUnavailableWithTheRunsSoFar() {
        AtomicInteger n = new AtomicInteger();
        FakeSession cobol = new FakeSession(i -> ok("x"));
        FakeSession java = new FakeSession(i -> {
            if (n.incrementAndGet() == 4) {
                throw new HarnessUnavailableException("the Java harness could not be started");
            }
            return ok("x");
        });
        VerificationReport r = check(new Preparation.Ready(cobol), new Preparation.Ready(java));
        assertThat(r.verdict()).isEqualTo(Verdict.UNAVAILABLE);
        assertThat(r.message()).isEqualTo("The Java harness could not be started.");
        assertThat(r.runsExecuted()).isEqualTo(3);
        assertThat(java.closed).isTrue();
    }

    @Test
    void anUnexpectedExceptionPropagatesAfterCleanup() {
        FakeSession cobol = new FakeSession(i -> ok("x"));
        FakeSession java = new FakeSession(i -> {
            throw new IllegalStateException("boom");
        });
        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> check(new Preparation.Ready(cobol), new Preparation.Ready(java)))
                .isInstanceOf(IllegalStateException.class).hasMessage("boom");
        assertThat(java.closed).isTrue();
        assertThat(cobol.closed).isTrue();
    }

    @Test
    void theRunCountIsHonoured() {
        FakeSession a = new FakeSession(i -> ok("x"));
        VerificationReport r = checker(new Preparation.Ready(a), new Preparation.Ready(new FakeSession(i -> ok("x"))))
                .check(COBOL, "Echo", "ignored", OPTIONS.withRuns(7), 1L);
        assertThat(r.runsExecuted()).isEqualTo(7);
        assertThat(a.seen).hasSize(7);
    }

    // ---- run records ----

    @Test
    void thereIsOneRunRecordPerRequestedRunWithTheInputsInOrder() {
        FakeSession cobol = new FakeSession(i -> ok("x\n"));
        FakeSession java = new FakeSession(i -> ok("x\n"));
        VerificationReport r = check(new Preparation.Ready(cobol), new Preparation.Ready(java));
        assertThat(r.runRecords()).hasSize(r.runsRequested());
        for (int k = 0; k < r.runRecords().size(); k++) {
            RunRecord record = r.runRecords().get(k);
            assertThat(record.index()).isEqualTo(k + 1);
            assertThat(record.inputLines()).isEqualTo(cobol.seen.get(k).lines());
            assertThat(record.outcome()).isEqualTo(RunRecord.Outcome.MATCHED);
            assertThat(record.details().orElseThrow().cobolOutput()).isEqualTo("x\n");
            assertThat(record.details().orElseThrow().javaOutput()).isEmpty();
        }
    }

    @Test
    void theCountsMatchTheOutcomesInTheRunList() {
        AtomicInteger n = new AtomicInteger();
        FakeSession cobol = new FakeSession(i -> ok("same\n"));
        FakeSession java = new FakeSession(i -> switch (n.incrementAndGet() % 10) {
            case 0 -> ok("other\n");
            case 5 -> new RunOutcome(OutcomeKind.CRASHED, "same\n");
            case 7 -> new RunOutcome(OutcomeKind.TIMEOUT, "");
            default -> ok("same\n");
        });
        VerificationReport r = checker(new Preparation.Ready(cobol), new Preparation.Ready(java))
                .check(COBOL, "Echo", "ignored", OPTIONS.withRuns(20), 1L);
        List<RunRecord> records = r.runRecords();
        assertThat(records).hasSize(r.runsExecuted()).hasSize(20);
        assertThat(records.stream().filter(x -> x.outcome() == RunRecord.Outcome.MATCHED).count())
                .isEqualTo(r.runsMatched()).isEqualTo(14);
        assertThat(records.stream().filter(x -> x.comparison() == ComparisonKind.MISMATCH).count())
                .isEqualTo(r.runsMismatched()).isEqualTo(6);
        assertThat(records.stream().filter(x -> x.comparison() == ComparisonKind.INCONCLUSIVE).count())
                .isEqualTo(r.runsInconclusive()).isZero();
        assertThat(records).extracting(RunRecord::outcome).filteredOn(o -> o != RunRecord.Outcome.MATCHED)
                .containsExactly(RunRecord.Outcome.CRASHED, RunRecord.Outcome.TIMEOUT, RunRecord.Outcome.MISMATCHED,
                        RunRecord.Outcome.CRASHED, RunRecord.Outcome.TIMEOUT, RunRecord.Outcome.MISMATCHED);
        assertThat(r.failures()).extracting(FailureDetail::run)
                .containsExactlyElementsOf(records.stream().filter(x -> x.comparison() == ComparisonKind.MISMATCH)
                        .map(RunRecord::index).limit(5).toList());
    }

    @Test
    void anEarlyStopKeepsTheRecordsOfTheExecutedRuns() {
        FakeSession cobol = new FakeSession(i -> new RunOutcome(OutcomeKind.TIMEOUT, ""));
        FakeSession java = new FakeSession(i -> new RunOutcome(OutcomeKind.TIMEOUT, ""));
        VerificationReport r = check(new Preparation.Ready(cobol), new Preparation.Ready(java));
        assertThat(r.runRecords()).hasSize(3)
                .allSatisfy(x -> assertThat(x.outcome()).isEqualTo(RunRecord.Outcome.TIMEOUT));
    }

    @Test
    void aRejectedProgramHasNoRunRecords() {
        VerificationReport r = check(new Preparation.Rejected("GnuCOBOL rejected the program", "e"),
                new Preparation.Ready(new FakeSession(i -> ok(""))));
        assertThat(r.runRecords()).isEmpty();
    }


    // ---- shrinking ----

    @Test
    void theFirstMismatchIsShrunkWithTheOpenSessions() {
        FakeSession cobol = new FakeSession(i -> ok("A\n"));
        FakeSession java = new FakeSession(i -> ok(Integer.parseInt(i.lines().get(0)) >= 5 ? "B\n" : "A\n"));
        EquivalenceChecker checker = new EquivalenceChecker((src, ctx, t) -> new Preparation.Ready(cobol),
                (cls, src, ctx, t) -> new Preparation.Ready(java), new InputGenerator(), new ProcessLauncher(),
                () -> Optional.empty(), Duration.ofSeconds(5));
        VerificationReport r = checker.check(COBOL, "Echo", "ignored", OPTIONS, 1L);

        assertThat(r.verdict()).isEqualTo(Verdict.FAILED);
        ShrunkFailure shrunk = r.shrunk().orElseThrow();
        assertThat(shrunk.detail().input()).containsExactly("5");
        assertThat(shrunk.candidatesAccepted()).isPositive();
        assertThat(shrunk.budgetExhausted()).isFalse();
        assertThat(shrunk.detail().expected()).isEqualTo("A\n");
        assertThat(shrunk.detail().actual()).isEqualTo("B\n");
        assertThat(shrunk.detail().run()).isEqualTo(r.failures().get(0).run());
        assertThat(r.timings().shrinkMillis()).isGreaterThanOrEqualTo(0);
        // The shrink runs used the same sessions as the main runs.
        assertThat(java.seen.size()).isGreaterThan(100);
        assertThat(cobol.seen.size()).isEqualTo(java.seen.size());
    }

    @Test
    void anInputThatCannotShrinkKeepsItsOriginalDetail() {
        // Every input mismatches, but the shrunk runs only mismatch while the line is exactly the original: none.
        FakeSession cobol = new FakeSession(i -> ok("A\n"));
        FakeSession java = new FakeSession(i -> ok("B\n"));
        EquivalenceChecker checker = new EquivalenceChecker((src, ctx, t) -> new Preparation.Ready(cobol),
                (cls, src, ctx, t) -> new Preparation.Ready(java), new InputGenerator(), new ProcessLauncher(),
                () -> Optional.empty(), Duration.ofSeconds(5));
        VerificationReport r = checker.check(COBOL, "Echo", "ignored", OPTIONS.withRuns(3), 1L);
        ShrunkFailure shrunk = r.shrunk().orElseThrow();
        // Everything mismatches, so the search reaches the smallest value, 0.
        assertThat(shrunk.detail().input()).containsExactly("0");
    }

    @Test
    void aPassingVerificationHasNoShrunkFailure() {
        VerificationReport r = check(new Preparation.Ready(new FakeSession(i -> ok("x"))),
                new Preparation.Ready(new FakeSession(i -> ok("x"))));
        assertThat(r.shrunk()).isEmpty();
    }

    @Test
    void aZeroShrinkBudgetKeepsTheOriginalInputAndSaysSo() {
        VerificationReport r = check(new Preparation.Ready(new FakeSession(i -> ok("A"))),
                new Preparation.Ready(new FakeSession(i -> ok("B"))));
        ShrunkFailure shrunk = r.shrunk().orElseThrow();
        assertThat(shrunk.budgetExhausted()).isTrue();
        assertThat(shrunk.detail().input()).isEqualTo(r.failures().get(0).input());
    }

    @Test
    void afterCloseSeesTheFinishedContext() {
        List<VerificationContext> seen = new java.util.ArrayList<>();
        EquivalenceChecker checker = new EquivalenceChecker((src, ctx, t) -> new Preparation.Ready(new FakeSession(i -> ok("x"))),
                (cls, src, ctx, t) -> new Preparation.Ready(new FakeSession(i -> ok("x"))), new InputGenerator(),
                new ProcessLauncher(), () -> Optional.empty(), Duration.ZERO, seen::add);
        checker.check(COBOL, "Echo", "ignored", OPTIONS.withRuns(2), 1L);
        assertThat(seen).hasSize(1);
        assertThat(seen.get(0).createdDirectories()).allSatisfy(d -> assertThat(d).doesNotExist());
    }
    // ---- with real compilers ----

    private static Path runtimeEntry() throws URISyntaxException {
        return Path.of(CobolNumeric.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    private static EquivalenceChecker realChecker() throws URISyntaxException {
        return new EquivalenceChecker(new CobcRunner(), new JavaRunner(runtimeEntry()), new InputGenerator(),
                Duration.ofSeconds(5));
    }

    @Test
    @Tag("cobc")
    void aHandMutatedSampleFailsAndTheOriginalPasses() throws IOException, URISyntaxException {
        CobcAvailability.assumeCobc();
        String source = Files.readString(RepoPaths.root().resolve("samples/payroll.cbl"));
        TranslationResult translation = Seance.translate(source);
        assertThat(translation.javaSource()).contains(".multiply(");
        VerifyOptions options = VerifyOptions.defaults().withRuns(20).withSeed(7L);

        VerificationReport original = realChecker().check(source, translation.className(),
                translation.javaSource(), options, 7L);
        assertThat(original.verdict()).as(original.message()).isEqualTo(Verdict.PASSED);
        assertThat(original.cobcVersion()).isPresent();

        String mutated = translation.javaSource().replaceFirst("\\.multiply\\(", ".add(");
        VerificationReport report = realChecker().check(source, translation.className(), mutated, options, 7L);
        assertThat(report.verdict()).as(report.message()).isEqualTo(Verdict.FAILED);
        assertThat(report.failures()).isNotEmpty();
        assertThat(report.failures().get(0).input()).isNotEmpty();
        assertThat(report.failures().get(0).firstDifferenceLine()).isPresent();
        assertThat(report.timings().totalMillis()).isPositive();
        assertThat(report.runsMismatched()).isPositive();
        ShrunkFailure shrunk = report.shrunk().orElseThrow();
        InputSchema schema = new InputGenerator().schema(new dev.seance.core.semantic.Validator()
                .validate(new dev.seance.core.parser.FrontEnd().parse(source)));
        TestInput shrunkInput = new TestInput(shrunk.detail().input());
        for (int i = 0; i < shrunkInput.lines().size(); i++) {
            assertThat(LineValidity.isValid(schema.entryForLine(i), shrunkInput.lines().get(i))).isTrue();
        }
        assertThat(Shrinker.measure(schema, shrunkInput))
                .isLessThanOrEqualTo(Shrinker.measure(schema, new TestInput(report.failures().get(0).input())));
        assertThat(shrunk.detail().expected()).isNotEqualTo(shrunk.detail().actual());
    }

    @Test
    void aCompilerCrashIsInconclusiveNotAFailure() {
        FakeSession java = new FakeSession(i -> ok(""));
        VerificationReport r = check(new Preparation.CompilerCrashed("unknown (signal)\ncobc: Please report this!"),
                new Preparation.Ready(java));
        assertThat(r.verdict()).isEqualTo(Verdict.INCONCLUSIVE);
        assertThat(r.message()).contains("GnuCOBOL crashed while compiling");
        assertThat(r.diagnostics()).hasValueSatisfying(d -> assertThat(d).contains("Please report this"));
        assertThat(r.runsExecuted()).isZero();
        assertThat(java.closed).isTrue();
    }

    // ---- with real compilers: regressions found by the properties ----

    /** Property 3 found that a threshold mutant (100 changed to 101) of grade-calculator was never detected. */
    @Test
    @Tag("cobc")
    void aThresholdMutantOfGradeCalculatorIsDetected() throws IOException, URISyntaxException {
        CobcAvailability.assumeCobc();
        String source = Files.readString(RepoPaths.root().resolve("samples/grade-calculator.cbl"));
        TranslationResult translation = Seance.translate(source);
        java.util.List<JavaMutator.Mutant> mutants = JavaMutator.mutants(translation.javaSource(),
                JavaMutator.Operator.DECIMAL_LITERAL);
        JavaMutator.Mutant threshold = mutants.stream()
                .filter(m -> m.description().contains("decimal(\"100\")") && m.description().endsWith("101"))
                .findFirst().orElseThrow();
        VerificationReport report = realChecker().check(source, translation.className(), threshold.source(),
                VerifyOptions.defaults().withSeed(1000L), 1000L);
        assertThat(report.verdict()).as(report.message()).isEqualTo(Verdict.FAILED);
        assertThat(report.failures()).isNotEmpty();
    }

    /** GnuCOBOL 3.2.0 segfaults on this condition; Property 2 found it with a generated program. */
    @Test
    @Tag("cobc")
    void aCobcSegmentationFaultIsInconclusive() throws IOException, URISyntaxException {
        CobcAvailability.assumeCobc();
        String source = String.join("\n",
                "       IDENTIFICATION DIVISION.",
                "       PROGRAM-ID. CRASHER.",
                "       DATA DIVISION.",
                "       WORKING-STORAGE SECTION.",
                "       77 S PIC S9(2)V99 VALUE 1.5.",
                "       PROCEDURE DIVISION.",
                "           IF NOT ZERO >= S ** 0",
                "              DISPLAY 'Y'",
                "           END-IF.",
                "           STOP RUN.") + "\n";
        VerificationReport report = new Verifier(runtimeEntry(), Verifier.defaultCobc())
                .verify(source, VerifyOptions.defaults().withRuns(3).withSeed(1L));
        assertThat(report.verdict()).as(report.message()).isEqualTo(Verdict.INCONCLUSIVE);
        assertThat(report.message()).contains("crashed while compiling");
    }
}