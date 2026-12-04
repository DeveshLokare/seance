package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.CobcAvailability;
import dev.seance.core.Seance;
import dev.seance.core.TieredTries;
import dev.seance.core.TranslationResult;
import dev.seance.core.ast.Accept;
import dev.seance.core.ast.Display;
import dev.seance.core.ast.Program;
import dev.seance.core.gen.ProgramArbitraries;
import dev.seance.core.print.CobolPrinter;
import dev.seance.core.samples.SampleFiles;
import dev.seance.core.verify.JavaMutator.Mutant;
import dev.seance.core.verify.JavaMutator.Operator;
import java.nio.file.Path;
import net.jqwik.api.GenerationMode;
import net.jqwik.api.Tag;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;

/** Feature: equivalence-checker. Verdicts, counters and the early stop, with scripted fake sessions. */
class EquivalenceCheckerProperties {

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

    /** What the two fake sessions answer for one input. */
    private record Step(OutcomeKind cobolKind, OutcomeKind javaKind, boolean sameOutput) {
        RunOutcome cobol() {
            return new RunOutcome(cobolKind, "A\r\n");
        }

        RunOutcome java() {
            return new RunOutcome(javaKind, sameOutput ? "A\n" : "B\n");
        }
    }

    @Provide
    Arbitrary<List<Step>> scripts() {
        // COMPLETED dominates, so scripts mix matches with the rarer kinds.
        Arbitrary<OutcomeKind> kind = Arbitraries.frequency(Tuple.of(12, OutcomeKind.COMPLETED),
                Tuple.of(2, OutcomeKind.CRASHED), Tuple.of(1, OutcomeKind.TIMEOUT),
                Tuple.of(1, OutcomeKind.OUTPUT_LIMIT));
        Arbitrary<Boolean> same = Arbitraries.frequency(Tuple.of(9, true), Tuple.of(1, false));
        Arbitrary<Step> step = Combinators.combine(kind, kind, same).as(Step::new);
        // Half of the scripts use the same kind on both sides, so passes and early stops are common.
        Arbitrary<Step> aligned = Combinators.combine(kind, same).as((k, s) -> new Step(k, k, s));
        return Arbitraries.oneOf(step, aligned).list().ofSize(200);
    }

    private static RunSession session(List<Step> script, boolean cobolSide, AtomicInteger calls) {
        return new RunSession() {
            @Override
            public RunOutcome run(TestInput input, Duration timeout) {
                Step step = script.get(calls.getAndIncrement());
                return cobolSide ? step.cobol() : step.java();
            }

            @Override
            public void close() {
            }
        };
    }

    /** Feature: equivalence-checker, Property 17: Verdicts and early stop follow the rules. */
    @Property(tries = 100)
    void verdictsAndEarlyStopFollowTheRules(@ForAll("scripts") List<Step> script,
                                            @ForAll @net.jqwik.api.constraints.IntRange(min = 1, max = 200) int runs,
                                            @ForAll long seed) {
        AtomicInteger cobolCalls = new AtomicInteger();
        AtomicInteger javaCalls = new AtomicInteger();
        RunSession cobol = session(script, true, cobolCalls);
        RunSession java = session(script, false, javaCalls);
        EquivalenceChecker checker = new EquivalenceChecker((src, ctx, t) -> new Preparation.Ready(cobol),
                (cls, src, ctx, t) -> new Preparation.Ready(java), new InputGenerator(), new ProcessLauncher(),
                Optional::empty, Duration.ZERO);

        VerificationReport report = checker.check(COBOL, "Echo", "ignored",
                VerifyOptions.defaults().withRuns(runs).withSeed(seed), seed);

        // The reference: walk the script with the comparison table.
        int executed = 0;
        int matched = 0;
        int mismatched = 0;
        int inconclusive = 0;
        int timedOutInputs = 0;
        boolean stoppedEarly = false;
        List<Integer> mismatchRuns = new ArrayList<>();
        for (int k = 0; k < runs && !stoppedEarly; k++) {
            Step step = script.get(k);
            executed++;
            switch (RunComparator.compare(step.cobol(), step.java()).kind()) {
                case MATCH -> matched++;
                case INCONCLUSIVE -> inconclusive++;
                case MISMATCH -> {
                    mismatched++;
                    mismatchRuns.add(k + 1);
                }
            }
            if (step.cobolKind() == OutcomeKind.TIMEOUT || step.javaKind() == OutcomeKind.TIMEOUT) {
                timedOutInputs++;
                stoppedEarly = timedOutInputs == 3;
            }
        }

        assertThat(report.runsRequested()).isEqualTo(runs);
        assertThat(report.runsExecuted()).isEqualTo(executed);
        assertThat(report.runsMatched()).isEqualTo(matched);
        assertThat(report.runsMismatched()).isEqualTo(mismatched);
        assertThat(report.runsInconclusive()).isEqualTo(inconclusive);
        assertThat(report.runsMatched() + report.runsMismatched() + report.runsInconclusive())
                .isEqualTo(report.runsExecuted());
        // No fake run happens after the third TIMEOUT input, and none is skipped before it.
        assertThat(cobolCalls).hasValue(executed);
        assertThat(javaCalls).hasValue(executed);
        assertThat(report.verdict()).isEqualTo(Verdicts.of(runs, executed, mismatched, inconclusive));
        assertThat(report.verdict()).isEqualTo(mismatched > 0 ? Verdict.FAILED
                : inconclusive > 0 || executed < runs ? Verdict.INCONCLUSIVE : Verdict.PASSED);
        assertThat(report.failures().stream().map(FailureDetail::run).toList())
                .isEqualTo(mismatchRuns.subList(0, Math.min(5, mismatchRuns.size())));
        assertThat(report.message().contains("Verification stopped after 3 timed-out runs;")).isEqualTo(stoppedEarly);
        if (stoppedEarly) {
            assertThat(report.message()).contains(executed + " of " + runs + " runs executed.");
        }
        assertThat(report.seed()).isEqualTo(seed);
    }

    // ---- Property 2: generated programs match GnuCOBOL ----

    @Provide
    Arbitrary<Program> programsWithAcceptAndDisplay() {
        return ProgramArbitraries.arbitraryProgram().filter(p -> VerifySupport.hasStatement(p, Accept.class)
                && VerifySupport.hasStatement(p, Display.class));
    }

    /** Feature: equivalence-checker, Property 2: Generated programs match GnuCOBOL. */
    @Property
    @TieredTries(10)
    @Tag("cobc")
    @Tag("slow")
    void generatedProgramsMatchGnuCobol(@ForAll("programsWithAcceptAndDisplay") Program program, @ForAll long seed) {
        CobcAvailability.assumeCobc();
        String source = new CobolPrinter().print(program);
        VerificationReport report = new Verifier(VerifySupport.runtimeEntry(), Verifier.defaultCobc())
                .verify(source, VerifySupport.propertyOptions().withSeed(seed));
        assertThat(report.verdict()).as(describe(source, report)).isNotIn(Verdict.FAILED, Verdict.UNAVAILABLE);
    }

    private static String describe(String source, VerificationReport report) {
        StringBuilder sb = new StringBuilder(report.message()).append("\nseed ").append(report.seed());
        report.shrunk().ifPresent(s -> sb.append("\nshrunk input ").append(s.detail().input())
                .append("\nexpected (GnuCOBOL) ").append(s.detail().expected())
                .append("\nactual (Java) ").append(s.detail().actual()));
        report.diagnostics().ifPresent(d -> sb.append("\ndiagnostics ").append(d));
        return sb.append("\n--- COBOL ---\n").append(source).toString();
    }

    // ---- Property 3: the checker detects mutants ----

    private record MutationPair(Path sample, Operator operator) {
        @Override
        public String toString() {
            return sample.getFileName() + " / " + operator;
        }

        long seed() {
            return 1000L + sample.getFileName().toString().hashCode() * 3L + operator.ordinal();
        }
    }

    @Provide
    Arbitrary<MutationPair> mutationPairs() {
        List<MutationPair> pairs = new ArrayList<>();
        for (Path sample : VerifySupport.samples()) {
            for (Operator operator : Operator.values()) {
                pairs.add(new MutationPair(sample, operator));
            }
        }
        return Arbitraries.of(pairs);
    }

    /** Feature: equivalence-checker, Property 3: The checker detects mutants. */
    @Property(generation = GenerationMode.EXHAUSTIVE)
    @Tag("cobc")
    @Tag("slow")
    void theCheckerDetectsMutants(@ForAll("mutationPairs") MutationPair pair) {
        CobcAvailability.assumeCobc();
        String source = SampleFiles.read(pair.sample());
        TranslationResult translation = Seance.translate(source);
        List<Mutant> mutants = JavaMutator.mutants(translation.javaSource(), pair.operator());
        if (mutants.isEmpty()) {
            System.out.println("MUTATION " + pair + ": no mutants");
            return;
        }
        boolean thorough = dev.seance.core.Tier.current().isThorough();
        VerifyOptions options = VerifySupport.propertyOptions().withSeed(pair.seed());
        int detected = 0;
        int invalid = 0;
        List<String> survivors = new ArrayList<>();
        try (VerifySupport.CompiledCobol cobol = new VerifySupport.CompiledCobol(source)) {
            EquivalenceChecker checker = VerifySupport.checker(cobol, Duration.ZERO);
            for (Mutant mutant : mutants) {
                VerificationReport report = checker.check(source, translation.className(), mutant.source(), options,
                        pair.seed());
                if (report.verdict() == Verdict.FAILED && !report.failures().isEmpty()) {
                    detected++;
                    if (!thorough) {
                        break;
                    }
                } else if (report.verdict() == Verdict.PASSED) {
                    survivors.add("line " + mutant.line() + ": " + mutant.description());
                } else {
                    invalid++;
                }
            }
        }
        survivors.forEach(s -> System.out.println("MUTATION " + pair + ": PASSED mutant, " + s));
        System.out.println("MUTATION " + pair + ": " + detected + " detected, " + survivors.size() + " passed, "
                + invalid + " other of " + mutants.size() + " mutants");
        assertThat(detected).as("%s: no mutant was detected; PASSED mutants: %s", pair, survivors).isPositive();
    }
}