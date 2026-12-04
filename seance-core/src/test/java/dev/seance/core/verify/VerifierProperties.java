package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.CobcAvailability;
import dev.seance.core.Seance;
import dev.seance.core.TieredTries;
import dev.seance.core.TranslationResult;
import dev.seance.core.gen.ProgramArbitraries;
import dev.seance.core.print.CobolPrinter;
import dev.seance.core.samples.SampleFiles;
import dev.seance.core.verify.JavaMutator.Mutant;
import dev.seance.core.verify.JavaMutator.Operator;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicReference;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.Assumptions;
import net.jqwik.api.Tag;

/** Feature: equivalence-checker. End-to-end properties of the verification facade, with real compilers. */
@Tag("cobc")
@Tag("slow")
class VerifierProperties {

    @Provide
    Arbitrary<Path> samples() {
        return Arbitraries.of(VerifySupport.samples());
    }

    /** Feature: equivalence-checker, Property 1: Samples pass verification. */
    @Property
    @TieredTries(3)
    void samplesPassVerification(@ForAll("samples") Path sample, @ForAll long seed) {
        CobcAvailability.assumeCobc();
        Verifier verifier = new Verifier(VerifySupport.runtimeEntry(), Verifier.defaultCobc());
        VerificationReport report = verifier.verify(SampleFiles.read(sample), VerifySupport.propertyOptions().withSeed(seed));
        assertThat(report.verdict()).as("%s, seed %d: %s", sample.getFileName(), seed, report.message())
                .isEqualTo(Verdict.PASSED);
        assertThat(report.runsExecuted()).isEqualTo(100);
        assertThat(report.runsMatched()).isEqualTo(100);
    }

    // ---- Property 5 ----

    /** Feature: equivalence-checker, Property 5: Reports are deterministic. */
    @Property
    @TieredTries(3)
    void reportsAreDeterministic(@ForAll("samples") Path sample, @ForAll boolean useMutant,
                                 @ForAll @IntRange(min = 0, max = 10_000) int mutantPick, @ForAll long seed)
            throws Exception {
        CobcAvailability.assumeCobc();
        String source = SampleFiles.read(sample);
        TranslationResult translation = Seance.translate(source);
        String java = translation.javaSource();
        if (useMutant) {
            List<Mutant> all = new ArrayList<>();
            for (Operator operator : Operator.values()) {
                all.addAll(JavaMutator.mutants(java, operator));
            }
            Assumptions.assumeFalse(all.isEmpty());
            java = all.get(mutantPick % all.size()).source();
        }
        VerifyOptions options = VerifySupport.propertyOptions().withRuns(20).withSeed(seed);
        try (VerifySupport.CompiledCobol cobol = new VerifySupport.CompiledCobol(source)) {
            EquivalenceChecker checker = VerifySupport.checker(cobol, Duration.ofSeconds(5));
            VerificationReport first = checker.check(source, translation.className(), java, options, seed);
            VerificationReport second = checker.check(source, translation.className(), java, options, seed);
            Assumptions.assumeTrue(allFinished(first) && allFinished(second),
                    "a run ended with a timeout or an output limit");
            boolean sameShrink = !first.shrunk().map(ShrunkFailure::budgetExhausted).orElse(false)
                    && !second.shrunk().map(ShrunkFailure::budgetExhausted).orElse(false);
            VerificationReport a = first.withoutTimings();
            VerificationReport b = second.withoutTimings();
            if (!sameShrink) {
                a = withoutShrink(a);
                b = withoutShrink(b);
            }
            assertThat(b).isEqualTo(a);
        }
    }

    private static boolean allFinished(VerificationReport r) {
        return r.runsExecuted() == r.runsRequested() && r.runsInconclusive() == 0
                && r.failures().stream().allMatch(f -> isFinished(f.expectedKind()) && isFinished(f.actualKind()))
                && r.shrunk().map(s -> isFinished(s.detail().expectedKind()) && isFinished(s.detail().actualKind()))
                        .orElse(true);
    }

    private static boolean isFinished(OutcomeKind kind) {
        return kind == OutcomeKind.COMPLETED || kind == OutcomeKind.CRASHED;
    }

    private static VerificationReport withoutShrink(VerificationReport r) {
        return new VerificationReport(r.verdict(), r.message(), r.runsRequested(), r.runsExecuted(), r.runsMatched(),
                r.runsMismatched(), r.runsInconclusive(), r.seed(), r.cobcVersion(), r.timings(), r.failures(),
                Optional.empty(), r.diagnostics(), r.runRecords());
    }

    // ---- Property 11 ----

    @Provide
    Arbitrary<String> anyProgram() {
        Arbitrary<String> samplePrograms = samples().map(SampleFiles::read);
        Arbitrary<String> generated = ProgramArbitraries.arbitraryProgram().map(p -> new CobolPrinter().print(p));
        Arbitrary<String> looping = RunSessionProperties.looping().map(RunSessionProperties.Looping::source);
        Arbitrary<String> printing = RunSessionProperties.printing().map(RunSessionProperties.Printing::source);
        return Arbitraries.oneOf(samplePrograms, generated, looping, printing);
    }

    /** Feature: equivalence-checker, Property 11: Verifications leave nothing behind. */
    @Property
    @TieredTries(5)
    void verificationsLeaveNothingBehind(@ForAll("anyProgram") String source, @ForAll long seed) throws Exception {
        CobcAvailability.assumeCobc();
        AtomicReference<List<Long>> pids = new AtomicReference<>(List.of());
        AtomicReference<List<Path>> directories = new AtomicReference<>(List.of());
        Verifier verifier = new Verifier(VerifySupport.runtimeEntry(), Verifier.defaultCobc(), new Semaphore(2),
                new ProcessLauncher(), ctx -> {
                    pids.set(ctx.startedPids());
                    directories.set(ctx.createdDirectories());
                });
        VerifyOptions options = VerifyOptions.defaults().withRuns(10).withSeed(seed)
                .withPerRunTimeout(Duration.ofSeconds(1));
        verifier.verify(source, options);

        assertThat(directories.get()).as("the verification created directories").isNotEmpty();
        assertThat(directories.get()).allSatisfy(d -> assertThat(Files.exists(d)).as(d.toString()).isFalse());
        long deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos();
        List<Long> alive;
        do {
            alive = pids.get().stream()
                    .filter(pid -> ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)).toList();
            if (!alive.isEmpty()) {
                Thread.sleep(50);
            }
        } while (!alive.isEmpty() && System.nanoTime() < deadline);
        assertThat(alive).as("processes still alive").isEmpty();
    }
}