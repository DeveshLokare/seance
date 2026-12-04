package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.seance.core.CobcAvailability;
import dev.seance.core.ParseException;
import dev.seance.core.RepoPaths;
import dev.seance.core.ast.Program;
import dev.seance.core.parser.FrontEnd;
import dev.seance.core.semantic.Validator;
import dev.seance.runtime.CobolNumeric;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VerifierTest {

    private static final String SIMPLE = String.join("\n",
            "       IDENTIFICATION DIVISION.",
            "       PROGRAM-ID. ECHO.",
            "       DATA DIVISION.",
            "       WORKING-STORAGE SECTION.",
            "       77 N PIC 9(3).",
            "       PROCEDURE DIVISION.",
            "           ACCEPT N.",
            "           DISPLAY N.",
            "           STOP RUN.") + "\n";

    private static final String FRACTION_ONLY = String.join("\n",
            "       IDENTIFICATION DIVISION.",
            "       PROGRAM-ID. FRACTION-ONLY.",
            "       DATA DIVISION.",
            "       WORKING-STORAGE SECTION.",
            "       77 F1 PIC V9.",
            "       77 F2 PIC SV9.",
            "       77 N  PIC 9(3).",
            "       77 R  PIC S9(3)V9 VALUE 42.",
            "       PROCEDURE DIVISION.",
            "           ACCEPT N.",
            "           ACCEPT F1.",
            "           ACCEPT F2.",
            "           DISPLAY N ' ' F1 ' ' F2.",
            "           DIVIDE F1 INTO N GIVING R.",
            "           DISPLAY R.",
            "           COMPUTE R = N / F1 + 1.",
            "           DISPLAY R.",
            "           ADD F1 F2 TO N.",
            "           DISPLAY N.",
            "           STOP RUN.") + "\n";

    @TempDir
    Path tmp;

    private static Path runtimeEntry() throws URISyntaxException {
        return Path.of(CobolNumeric.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    /** Counts process starts; can be told to fail every start. */
    private static final class CountingLauncher extends ProcessLauncher {
        final AtomicInteger starts = new AtomicInteger();
        final AtomicBoolean failStarts = new AtomicBoolean();

        @Override
        Process start(VerificationContext ctx, List<String> command, Path dir, Map<String, String> env,
                      Set<String> removals) throws IOException {
            starts.incrementAndGet();
            if (failStarts.get()) {
                throw new IllegalStateException("start refused");
            }
            return super.start(ctx, command, dir, env, removals);
        }
    }

    // ---- no cobc needed ----

    @Test
    void verifyMutantRejectsForeignMutant() throws Exception {
        String payroll = dev.seance.core.samples.SampleFiles.read(
                dev.seance.core.RepoPaths.samples().resolve("payroll.cbl"));
        String tax = dev.seance.core.samples.SampleFiles.read(
                dev.seance.core.RepoPaths.samples().resolve("tax-calculator.cbl"));
        JavaMutator.Mutant foreign = JavaMutator.all(dev.seance.core.Seance.translate(payroll).javaSource()).get(0);
        CountingLauncher launcher = new CountingLauncher();
        CobcRunner cobc = new CobcRunner(System.getenv("PATH"), launcher, System.getProperty("os.name"));
        Verifier verifier = new Verifier(runtimeEntry(), cobc, new Semaphore(2), launcher, ctx -> { });

        // A mutant of another program, and a mutant of this program whose source was altered afterwards.
        assertThatThrownBy(() -> verifier.verifyMutant(tax, VerifyOptions.defaults(), foreign))
                .isInstanceOf(IllegalArgumentException.class);
        JavaMutator.Mutant own = JavaMutator.all(dev.seance.core.Seance.translate(tax).javaSource()).get(0);
        JavaMutator.Mutant tampered = new JavaMutator.Mutant(own.operator(), own.site(), own.line(),
                own.description(), own.source() + "\n// extra");
        assertThatThrownBy(() -> verifier.verifyMutant(tax, VerifyOptions.defaults(), tampered))
                .isInstanceOf(IllegalArgumentException.class);
        // Validation still comes first: an unsupported program is a SeanceException, whatever the mutant.
        assertThatThrownBy(() -> verifier.verifyMutant(SIMPLE.replace("STOP RUN.", "GO TO X."),
                VerifyOptions.defaults(), own)).isInstanceOf(dev.seance.core.SeanceException.class);
        assertThat(launcher.starts).as("nothing was started, cobc --version included").hasValue(0);
    }

    @Test
    void sourceOverFiftyKilobytesIsRejectedBeforeAnythingStarts() throws Exception {
        CountingLauncher launcher = new CountingLauncher();
        CobcRunner cobc = new CobcRunner(System.getenv("PATH"), launcher, System.getProperty("os.name"));
        Verifier verifier = new Verifier(runtimeEntry(), cobc, new Semaphore(2), launcher, ctx -> { });
        String big = "x".repeat(Verifier.MAX_SOURCE_BYTES + 1);
        assertThatThrownBy(() -> verifier.verify(big, VerifyOptions.defaults()))
                .isInstanceOfSatisfying(ParseException.class, e -> {
                    assertThat(e.line()).isEqualTo(1);
                    assertThat(e.column()).isEqualTo(1);
                    assertThat(e.getMessage()).contains("50 KB").contains("51201");
                });
        assertThat(launcher.starts).hasValue(0);
        // Exactly 50 KB is not rejected for its size (it fails to parse instead).
        assertThatThrownBy(() -> verifier.verify("x".repeat(Verifier.MAX_SOURCE_BYTES), VerifyOptions.defaults()))
                .isInstanceOf(ParseException.class).hasMessageNotContaining("50 KB");
    }

    @Test
    void theSizeLimitCountsUtf8BytesNotCharacters() throws Exception {
        Verifier verifier = new Verifier(runtimeEntry(), new CobcRunner(""));
        String twoByteChars = "\u00e9".repeat(Verifier.MAX_SOURCE_BYTES / 2 + 1);
        assertThatThrownBy(() -> verifier.verify(twoByteChars, VerifyOptions.defaults()))
                .isInstanceOf(ParseException.class).hasMessageContaining("50 KB");
    }

    @Test
    void aParseErrorPropagatesUnchanged() throws Exception {
        Verifier verifier = new Verifier(runtimeEntry(), new CobcRunner(""));
        assertThatThrownBy(() -> verifier.verify("       THIS IS NOT COBOL.\n", VerifyOptions.defaults()))
                .isInstanceOf(ParseException.class);
    }

    @Test
    void missingCobcGivesUnavailableWithTheSeed() throws Exception {
        Path empty = Files.createDirectories(tmp.resolve("empty"));
        Verifier verifier = new Verifier(runtimeEntry(), new CobcRunner(empty.toString()));
        VerificationReport r = verifier.verify(SIMPLE, VerifyOptions.defaults().withSeed(99L));
        assertThat(r.verdict()).isEqualTo(Verdict.UNAVAILABLE);
        assertThat(r.message()).startsWith("GnuCOBOL not available: ").contains("not found on PATH");
        assertThat(r.seed()).isEqualTo(99L);
        assertThat(r.runsExecuted()).isZero();
        assertThat(r.cobcVersion()).isEmpty();
    }

    @Test
    void aBatchWrapperFirstOnPathGivesExactlyTheWrapperMessage() throws Exception {
        Path bin = Files.createDirectories(tmp.resolve("bin"));
        Files.writeString(bin.resolve("cobc.cmd"), "@echo off\n");
        CountingLauncher launcher = new CountingLauncher();
        CobcRunner cobc = new CobcRunner(bin.toString(), launcher, "Windows 11");
        Verifier verifier = new Verifier(runtimeEntry(), cobc, new Semaphore(2), launcher, ctx -> { });
        VerificationReport r = verifier.verify(SIMPLE, VerifyOptions.defaults());
        assertThat(r.verdict()).isEqualTo(Verdict.UNAVAILABLE);
        assertThat(r.message()).isEqualTo(CobcLookup.BATCH_WRAPPER_MESSAGE);
        assertThat(launcher.starts).hasValue(0);
    }

    @Test
    void aRandomSeedIsChosenAndReportedWhenNoneIsGiven() throws Exception {
        Path empty = Files.createDirectories(tmp.resolve("empty"));
        Verifier verifier = new Verifier(runtimeEntry(), new CobcRunner(empty.toString()));
        long a = verifier.verify(SIMPLE, VerifyOptions.defaults()).seed();
        long b = verifier.verify(SIMPLE, VerifyOptions.defaults()).seed();
        assertThat(a).isNotEqualTo(b);
    }

    // ---- with cobc: the tool checks and permits ----

    private static CobcRunner primed(CountingLauncher launcher) {
        CobcRunner cobc = new CobcRunner(System.getenv("PATH"), launcher, System.getProperty("os.name"));
        assertThat(cobc.status().available()).isTrue();
        launcher.starts.set(0);
        return cobc;
    }

    /**
     * Regression: a menu loop that ends only on {@code WS-AGAIN = 'N' OR WS-AGAIN = 'n'} (PIC X) ran out of input
     * in most runs, so both sides looped until the timeout and the verdict was INCONCLUSIVE. The generator now
     * tries the literals that conditions compare an alphanumeric ACCEPT target with.
     */
    @Test
    @Tag("cobc")
    void theMenuLoopFixturePassesForFiveSeeds() throws Exception {
        CobcAvailability.assumeCobc();
        String source = Files.readString(SchemaBuilderTest.menuFixture());
        Verifier verifier = new Verifier(runtimeEntry(), Verifier.defaultCobc());
        for (long seed : new long[] {1L, 2L, 3L, 42L, 2024L}) {
            VerificationReport r = verifier.verify(source, VerifySupport.propertyOptions().withRuns(50).withSeed(seed));
            assertThat(r.verdict()).as("seed %d: %s", seed, r.message()).isEqualTo(Verdict.PASSED);
            assertThat(r.runsExecuted()).isEqualTo(50);
            assertThat(r.runsInconclusive()).as("seed %d inconclusive runs", seed).isLessThanOrEqualTo(5);
        }
    }

    @Test
    @Tag("cobc")
    void aMissingRuntimeEntryIsUnavailable() throws Exception {
        CobcAvailability.assumeCobc();
        CountingLauncher launcher = new CountingLauncher();
        Path missing = tmp.resolve("no-such-runtime.jar");
        Verifier verifier = new Verifier(missing, primed(launcher), new Semaphore(2), launcher, ctx -> { });
        VerificationReport r = verifier.verify(SIMPLE, VerifyOptions.defaults());
        assertThat(r.verdict()).isEqualTo(Verdict.UNAVAILABLE);
        assertThat(r.message()).startsWith("Runtime not found: ").contains(missing.toString());
        assertThat(launcher.starts).hasValue(0);
    }

    @Test
    @Tag("cobc")
    void anUnsetEnvironmentVariableIsNamedInTheMessage() {
        CobcAvailability.assumeCobc();
        org.junit.jupiter.api.Assumptions.assumeTrue(System.getenv("SEANCE_RUNTIME_JAR") == null);
        VerificationReport r = Verifier.fromEnvironment().verify(SIMPLE, VerifyOptions.defaults());
        assertThat(r.verdict()).isEqualTo(Verdict.UNAVAILABLE);
        assertThat(r.message()).isEqualTo("Runtime not found: SEANCE_RUNTIME_JAR is not set");
    }

    @Test
    @Tag("cobc")
    void busyWhenBothPermitsAreTakenAndNothingIsStarted() throws Exception {
        CobcAvailability.assumeCobc();
        CountingLauncher launcher = new CountingLauncher();
        Semaphore none = new Semaphore(0);
        Verifier verifier = new Verifier(runtimeEntry(), primed(launcher), none, launcher, ctx -> { });
        VerificationReport r = verifier.verify(SIMPLE, VerifyOptions.defaults().withSeed(5L));
        assertThat(r.verdict()).isEqualTo(Verdict.BUSY);
        assertThat(r.message()).isEqualTo("S\u00e9ance is busy verifying other programs; try again in a few seconds");
        assertThat(r.runsExecuted()).isZero();
        assertThat(launcher.starts).hasValue(0);
        assertThat(none.availablePermits()).isZero();
    }

    @Test
    @Tag("cobc")
    void theTwoPermitsAreTakenOneAtATime() throws Exception {
        CobcAvailability.assumeCobc();
        CountingLauncher launcher = new CountingLauncher();
        Semaphore permits = new Semaphore(2);
        permits.acquire();
        AtomicReference<Integer> during = new AtomicReference<>();
        Verifier verifier = new Verifier(runtimeEntry(), primed(launcher), permits, launcher,
                ctx -> during.set(permits.availablePermits()));
        VerificationReport r = verifier.verify(SIMPLE, VerifyOptions.defaults().withRuns(3).withSeed(1L));
        assertThat(r.verdict()).isEqualTo(Verdict.PASSED);
        // After the context closed the permit is still held; it returns right after.
        assertThat(during.get()).isZero();
        assertThat(permits.availablePermits()).isEqualTo(1);
    }

    @Test
    @Tag("cobc")
    void thePermitComesBackAfterAnException() throws Exception {
        CobcAvailability.assumeCobc();
        CountingLauncher launcher = new CountingLauncher();
        Semaphore permits = new Semaphore(1);
        Verifier verifier = new Verifier(runtimeEntry(), primed(launcher), permits, launcher, ctx -> { });
        launcher.failStarts.set(true);
        assertThatThrownBy(() -> verifier.verify(SIMPLE, VerifyOptions.defaults().withRuns(3)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("start refused");
        assertThat(permits.availablePermits()).isEqualTo(1);
    }

    // ---- with cobc: the full pipeline ----

    @Test
    @Tag("cobc")
    void aSamplePassesAndNothingIsLeftBehind() throws Exception {
        CobcAvailability.assumeCobc();
        String source = Files.readString(RepoPaths.root().resolve("samples/simple-interest.cbl"));
        List<Long> pids = new java.util.ArrayList<>();
        List<Path> dirs = new java.util.ArrayList<>();
        Verifier verifier = new Verifier(runtimeEntry(), Verifier.defaultCobc(), new Semaphore(2),
                new ProcessLauncher(), ctx -> {
                    pids.addAll(ctx.startedPids());
                    dirs.addAll(ctx.createdDirectories());
                });
        VerificationReport r = verifier.verify(source, VerifyOptions.defaults().withSeed(11L));
        assertThat(r.verdict()).as(r.message()).isEqualTo(Verdict.PASSED);
        assertThat(r.runsExecuted()).isEqualTo(100);
        assertThat(r.runsMatched()).isEqualTo(100);
        assertThat(r.cobcVersion().orElseThrow()).startsWith("cobc (GnuCOBOL) 3.");
        assertThat(pids).isNotEmpty();
        for (long pid : pids) {
            assertThat(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)).as("pid " + pid).isFalse();
        }
        assertThat(dirs).isNotEmpty().allSatisfy(d -> assertThat(d).doesNotExist());
    }

    @Test
    @Tag("cobc")
    void fractionOnlyAcceptTargetsPass() throws Exception {
        CobcAvailability.assumeCobc();
        Program program = new Validator().validate(new FrontEnd().parse(FRACTION_ONLY));
        InputSchema schema = new InputGenerator().schema(program);
        assertThat(schema.entries()).hasSize(3);
        SchemaEntry n = schema.entries().get(0);
        SchemaEntry f1 = schema.entries().get(1);
        SchemaEntry f2 = schema.entries().get(2);
        assertThat(n.fractionOnly()).isFalse();
        assertThat(f1.fractionOnly()).isTrue();
        assertThat(f1.divisorTarget()).isTrue();
        assertThat(f2.fractionOnly()).isTrue();
        for (TestInput input : new InputGenerator().generateAll(schema, 123L, 100)) {
            assertThat(input.lines().get(1)).isEmpty();
            assertThat(input.lines().get(2)).isEmpty();
        }

        VerificationReport r = new Verifier(runtimeEntry(), Verifier.defaultCobc()).verify(FRACTION_ONLY,
                VerifyOptions.defaults().withSeed(123L));
        assertThat(r.verdict()).as(r.message()).isEqualTo(Verdict.PASSED);
        assertThat(r.runsExecuted()).isEqualTo(100);
    }
}