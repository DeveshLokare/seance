package dev.seance.core.samples;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import dev.seance.core.CobcAvailability;

/** Req 3.15: every sample compiles with GnuCOBOL. Skipped when cobc is not on PATH. */
@Tag("cobc")
class SampleCobcTest {

    private static final long TIMEOUT_SECONDS = 5;

    static List<Path> samples() {
        return SampleFiles.cblFiles();
    }

    @BeforeEach
    void requireCobc() {
        CobcAvailability.assumeCobc();
    }

    @ParameterizedTest
    @MethodSource("samples")
    void compilesWithCobc(Path sample) throws Exception {
        Path dir = Files.createTempDirectory("seance-cobc-");
        try {
            Path source = dir.resolve(sample.getFileName());
            Files.copy(sample, source);
            ProcessBuilder pb = new ProcessBuilder(List.of("cobc", "-x", source.getFileName().toString()))
                    .directory(dir.toFile())
                    .redirectErrorStream(true);
            Process process = pb.start();
            boolean finished = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
            }
            String output = new String(process.getInputStream().readNBytes(64 * 1024), StandardCharsets.UTF_8);
            assertThat(finished).as("cobc finished within " + TIMEOUT_SECONDS + " s").isTrue();
            assertThat(process.exitValue()).as("cobc output:%n%s", output).isZero();
        } finally {
            deleteRecursively(dir);
        }
    }

    private static void deleteRecursively(Path dir) throws IOException {
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        }
    }
}
