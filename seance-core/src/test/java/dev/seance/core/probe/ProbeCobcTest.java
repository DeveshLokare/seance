package dev.seance.core.probe;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import dev.seance.core.CobcAvailability;

/**
 * Runs every probe with the local cobc and compares stdout byte for byte with the recorded
 * {@code .expected} file (recorded with the Linux Dev_Image). Skipped when cobc is not on PATH.
 */
@Tag("cobc")
class ProbeCobcTest {

    private static final long TIMEOUT_SECONDS = 10;

    static List<Path> probes() {
        return ProbeFiles.cblFiles();
    }

    @BeforeEach
    void requireCobc() {
        CobcAvailability.assumeCobc();
    }

    @ParameterizedTest
    @MethodSource("probes")
    void localCobcMatchesRecordedOutput(Path probe) throws Exception {
        String name = ProbeFiles.name(probe);
        Assumptions.assumeFalse(isWindows() && ProbeFiles.VERSION_DEPENDENT.contains(name),
                name + " differs on the Windows build (see verification/README.md); skipped");
        Path dir = Files.createTempDirectory("seance-probe-");
        try {
            Path source = dir.resolve(probe.getFileName());
            Files.copy(probe, source);
            Process compile = new ProcessBuilder(List.of("cobc", "-x", "-o", "prog", source.getFileName().toString()))
                    .directory(dir.toFile()).redirectErrorStream(true).start();
            compile.getInputStream().readNBytes(64 * 1024);
            assertThat(compile.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
            if (ProbeFiles.expectsCompileError(probe)) {
                assertThat(compile.exitValue()).as("cobc must reject " + name).isNotZero();
                return;
            }
            assertThat(compile.exitValue()).as("cobc must accept " + name).isZero();

            Process run = new ProcessBuilder(List.of(dir.resolve(executable()).toString()))
                    .directory(dir.toFile()).redirectErrorStream(false).start();
            try (OutputStream stdin = run.getOutputStream()) {
                stdin.write(ProbeFiles.input(probe));
            } catch (IOException ignored) {
                // The program may exit before reading all of its input.
            }
            byte[] actual = run.getInputStream().readNBytes(64 * 1024);
            if (!run.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                run.destroyForcibly();
            }
            String text = new String(actual, StandardCharsets.ISO_8859_1);
            if (isWindows()) {
                // The Windows build writes DISPLAY lines in text mode (CRLF); the recording is from Linux.
                text = text.replace("\r\n", "\n");
            }
            assertThat(text)
                    .as("output of probe %s", name)
                    .isEqualTo(new String(ProbeFiles.expected(probe), StandardCharsets.ISO_8859_1));
        } finally {
            deleteRecursively(dir);
        }
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    private static String executable() {
        return isWindows() ? "prog.exe" : "prog";
    }

    /** Best effort: Windows may keep the executable locked for a moment after it exits. */
    private static void deleteRecursively(Path dir) throws IOException {
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    p.toFile().deleteOnExit();
                }
            }
        }
    }
}
