package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.CobcAvailability;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CobcRunnerTest {

    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase().contains("win");

    @TempDir
    Path tmp;

    /** Counts process starts and otherwise behaves like the real launcher. */
    private static final class CountingLauncher extends ProcessLauncher {
        final AtomicInteger starts = new AtomicInteger();

        @Override
        Process start(VerificationContext ctx, List<String> command, Path dir, Map<String, String> env,
                      Set<String> removals) throws IOException {
            starts.incrementAndGet();
            return super.start(ctx, command, dir, env, removals);
        }
    }

    @Test
    void pathWithoutCobcIsUnavailableWithAReason() throws IOException {
        Path empty = Files.createDirectories(tmp.resolve("empty"));
        CobcStatus status = new CobcRunner(empty.toString()).status();
        assertThat(status.available()).isFalse();
        assertThat(status.message()).isEqualTo("GnuCOBOL not available: cobc was not found on PATH");
        assertThat(status.executable()).isEmpty();
    }

    @Test
    void batchWrapperGivesTheExactMessageAndStartsNothing() throws IOException {
        Path dir = Files.createDirectories(tmp.resolve("bin"));
        Files.writeString(dir.resolve("cobc.cmd"), "@echo off\n");
        CountingLauncher launcher = new CountingLauncher();
        CobcStatus status = new CobcRunner(dir.toString(), launcher, "Windows 11").status();
        assertThat(status.available()).isFalse();
        assertThat(status.message()).isEqualTo(
                "cobc must be an executable (cobc.exe); batch wrappers are not supported. "
                        + "Use scripts/test-in-docker instead.");
        assertThat(launcher.starts).hasValue(0);
    }

    @Test
    void oldVersionNamesTheVersionAndRequiresThree() throws IOException {
        Assumptions.assumeFalse(WINDOWS, "needs a shell-script stand-in for cobc");
        Path dir = Files.createDirectories(tmp.resolve("bin"));
        Path fake = Files.writeString(dir.resolve("cobc"), "#!/bin/sh\necho 'cobc (GnuCOBOL) 2.2.0'\n");
        Assumptions.assumeTrue(fake.toFile().setExecutable(true));
        CobcStatus status = new CobcRunner(dir.toString()).status();
        assertThat(status.available()).isFalse();
        assertThat(status.message()).contains("cobc (GnuCOBOL) 2.2.0").contains("GnuCOBOL 3.x is required");
    }

    @Test
    void failingVersionCommandIsUnavailable() throws IOException {
        Assumptions.assumeFalse(WINDOWS, "needs a shell-script stand-in for cobc");
        Path dir = Files.createDirectories(tmp.resolve("bin"));
        Path fake = Files.writeString(dir.resolve("cobc"), "#!/bin/sh\nexit 3\n");
        Assumptions.assumeTrue(fake.toFile().setExecutable(true));
        assertThat(new CobcRunner(dir.toString()).status().message()).contains("exited with status 3");
    }

    @Test
    void successIsCachedAndFailureIsNot() throws IOException {
        Assumptions.assumeFalse(WINDOWS, "needs a shell-script stand-in for cobc");
        Path dir = Files.createDirectories(tmp.resolve("bin"));
        Path fake = dir.resolve("cobc");
        CountingLauncher launcher = new CountingLauncher();
        CobcRunner runner = new CobcRunner(dir.toString(), launcher, "Linux");

        assertThat(runner.status().available()).isFalse();
        assertThat(launcher.starts).hasValue(0);

        Files.writeString(fake, "#!/bin/sh\nexit 1\n");
        Assumptions.assumeTrue(fake.toFile().setExecutable(true));
        assertThat(runner.status().available()).isFalse();
        assertThat(launcher.starts).hasValue(1);
        assertThat(runner.status().available()).isFalse();
        assertThat(launcher.starts).hasValue(2);

        Files.writeString(fake, "#!/bin/sh\necho 'cobc (GnuCOBOL) 3.2.0'\n");
        CobcStatus ok = runner.status();
        assertThat(ok.available()).isTrue();
        assertThat(ok.version()).contains("cobc (GnuCOBOL) 3.2.0");
        assertThat(launcher.starts).hasValue(3);
        runner.status();
        runner.status();
        assertThat(launcher.starts).hasValue(3);
    }

    @Test
    void windowsLookupFindsAnExeByName() throws IOException {
        Path dir = Files.createDirectories(tmp.resolve("bin"));
        Files.writeString(dir.resolve("cobc.exe"), "not a real executable");
        CountingLauncher launcher = new CountingLauncher();
        CobcStatus status = new CobcRunner(dir.toString(), launcher, "Windows 11").status();
        // On Windows the fake .exe cannot start; elsewhere the file is not executable. Either way cobc.exe was chosen.
        assertThat(status.available()).isFalse();
        assertThat(status.message()).startsWith("GnuCOBOL not available: ").doesNotContain("not found on PATH");
    }

    // ---- tests that need a real cobc ----

    private static final String HELLO = """
           IDENTIFICATION DIVISION.
           PROGRAM-ID. HELLO.
           PROCEDURE DIVISION.
           MAIN-PARA.
               DISPLAY 'HI'.
               STOP RUN.
    """;

    private static final String ECHO = """
           IDENTIFICATION DIVISION.
           PROGRAM-ID. ECHO.
           DATA DIVISION.
           WORKING-STORAGE SECTION.
           01 WS-NAME PIC X(10).
           PROCEDURE DIVISION.
           MAIN-PARA.
               ACCEPT WS-NAME.
               DISPLAY 'GOT ' WS-NAME.
               STOP RUN.
    """;

    private static final Duration T = Duration.ofSeconds(5);

    private static Preparation prepare(CobcRunner runner, VerificationContext ctx, String source) {
        return runner.prepare(source, ctx, Duration.ofSeconds(30));
    }

    /** Regression for the compile timeout: cobc stopped by its compile timeout is TimedOut, not Rejected. */
    @Test
    @Tag("cobc")
    void aCompileLongerThanTheCompileTimeoutIsTimedOut() {
        CobcAvailability.assumeCobc();
        CobcRunner runner = new CobcRunner();
        assertThat(runner.status().available()).isTrue(); // detect first, so only the compile meets the limit
        try (VerificationContext ctx = VerificationContext.open(new ProcessLauncher())) {
            assertThat(runner.prepare(ECHO, ctx, Duration.ofMillis(1))).isInstanceOf(Preparation.TimedOut.class);
        }
    }

    @Test
    @Tag("cobc")
    void realCobcReportsAThreeDotXVersion() {
        CobcAvailability.assumeCobc();
        CobcStatus status = new CobcRunner().status();
        assertThat(status.available()).as(status.message()).isTrue();
        assertThat(status.version().orElseThrow()).startsWith("cobc (GnuCOBOL) 3.");
    }

    @Test
    @Tag("cobc")
    void compilesOnceAndRunsThreeInputs() {
        CobcAvailability.assumeCobc();
        CountingLauncher launcher = new CountingLauncher();
        CobcRunner runner = new CobcRunner(System.getenv("PATH"), launcher, System.getProperty("os.name"));
        try (VerificationContext ctx = VerificationContext.open(launcher)) {
            Preparation prep = prepare(runner, ctx, ECHO);
            assertThat(prep).isInstanceOf(Preparation.Ready.class);
            int startsAfterCompile = launcher.starts.get();
            try (RunSession session = ((Preparation.Ready) prep).session()) {
                for (String line : List.of("AB", "", "0123456789XYZ")) {
                    RunOutcome outcome = session.run(TestInput.of(line), T);
                    assertThat(outcome.kind()).isEqualTo(OutcomeKind.COMPLETED);
                    String expected = "GOT " + (line + "          ").substring(0, 10);
                    assertThat(outcome.stdout().replace("\r\n", "\n")).isEqualTo(expected + "\n");
                }
            }
            assertThat(launcher.starts.get() - startsAfterCompile).isEqualTo(3);
        }
    }

    @Test
    @Tag("cobc")
    void aRejectedProgramGivesDiagnostics() {
        CobcAvailability.assumeCobc();
        CobcRunner runner = new CobcRunner();
        try (VerificationContext ctx = VerificationContext.open(new ProcessLauncher())) {
            Preparation prep = prepare(runner, ctx, "THIS IS NOT COBOL\n");
            assertThat(prep).isInstanceOf(Preparation.Rejected.class);
            Preparation.Rejected rejected = (Preparation.Rejected) prep;
            assertThat(rejected.diagnostics()).isNotBlank();
            assertThat(rejected.diagnostics().length()).isLessThanOrEqualTo(64 * 1024);
        }
    }

    @Test
    @Tag("cobc")
    void completedAndCrashedAreClassified() {
        CobcAvailability.assumeCobc();
        CobcRunner runner = new CobcRunner();
        String crash = """
               IDENTIFICATION DIVISION.
               PROGRAM-ID. BOOM.
               PROCEDURE DIVISION.
               MAIN-PARA.
                   DISPLAY 'BEFORE'.
                   MOVE 7 TO RETURN-CODE.
                   STOP RUN.
        """;
        try (VerificationContext ctx = VerificationContext.open(new ProcessLauncher())) {
            try (RunSession ok = ((Preparation.Ready) prepare(runner, ctx, HELLO)).session()) {
                RunOutcome outcome = ok.run(TestInput.of(), T);
                assertThat(outcome.kind()).isEqualTo(OutcomeKind.COMPLETED);
                assertThat(outcome.stdout()).startsWith("HI");
            }
            try (RunSession bad = ((Preparation.Ready) prepare(runner, ctx, crash)).session()) {
                RunOutcome outcome = bad.run(TestInput.of(), T);
                assertThat(outcome.kind()).isEqualTo(OutcomeKind.CRASHED);
                assertThat(outcome.stdout()).startsWith("BEFORE");
            }
        }
    }

    @Test
    @Tag("cobc")
    void aProgramWithoutAcceptCompletesWithHugeStdin() {
        CobcAvailability.assumeCobc();
        CobcRunner runner = new CobcRunner();
        String big = "x".repeat(1000);
        TestInput input = new TestInput(java.util.Collections.nCopies(100, big));
        try (VerificationContext ctx = VerificationContext.open(new ProcessLauncher());
                RunSession session = ((Preparation.Ready) prepare(runner, ctx, HELLO)).session()) {
            RunOutcome outcome = session.run(input, T);
            assertThat(outcome.kind()).isEqualTo(OutcomeKind.COMPLETED);
        }
    }

    @Test
    @Tag("cobc")
    void aLoopingProgramTimesOutAndOutputIsCapped() {
        CobcAvailability.assumeCobc();
        CobcRunner runner = new CobcRunner();
        String loop = """
               IDENTIFICATION DIVISION.
               PROGRAM-ID. LOOPY.
               PROCEDURE DIVISION.
               MAIN-PARA.
                   PERFORM UNTIL 1 = 2
                       DISPLAY 'AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA'
                   END-PERFORM.
                   STOP RUN.
        """;
        String silent = """
               IDENTIFICATION DIVISION.
               PROGRAM-ID. SPIN.
               DATA DIVISION.
               WORKING-STORAGE SECTION.
               01 N PIC 9 VALUE 0.
               PROCEDURE DIVISION.
               MAIN-PARA.
                   PERFORM UNTIL N = 2
                       MOVE 0 TO N
                   END-PERFORM.
                   STOP RUN.
        """;
        try (VerificationContext ctx = VerificationContext.open(new ProcessLauncher())) {
            try (RunSession s = ((Preparation.Ready) prepare(runner, ctx, loop)).session()) {
                RunOutcome outcome = s.run(TestInput.of(), T);
                assertThat(outcome.kind()).isEqualTo(OutcomeKind.OUTPUT_LIMIT);
                assertThat(outcome.stdout()).hasSize(64 * 1024);
            }
            try (RunSession s = ((Preparation.Ready) prepare(runner, ctx, silent)).session()) {
                RunOutcome outcome = s.run(TestInput.of(), Duration.ofMillis(500));
                assertThat(outcome.kind()).isEqualTo(OutcomeKind.TIMEOUT);
            }
        }
    }

    @Test
    void compilerCrashesAreToldApartFromErrorsInTheProgram() {
        assertThat(CobcRunner.isCompilerCrash("unknown (signal)\ncobc: aborting compile of prog.cbl at line 9\n"
                + "cobc: Please report this!")).isTrue();
        assertThat(CobcRunner.isCompilerCrash("prog.cbl:8: error: syntax error, unexpected END-IF")).isFalse();
        assertThat(CobcRunner.isCompilerCrash("")).isFalse();
    }
}