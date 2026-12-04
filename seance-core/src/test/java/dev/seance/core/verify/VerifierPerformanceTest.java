package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.CobcAvailability;
import dev.seance.core.samples.SampleFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Success criterion of product.md: verification of a bundled sample with 100 runs takes under 30 s. The timings
 * of every sample go to {@code target/verify-timings.md}; run it alone on one CPU with
 * {@code scripts/test-in-docker --cpus 1 -- -pl seance-core -am -Dtest=VerifierPerformanceTest
 * -Dsurefire.failIfNoSpecifiedTests=false}.
 */
@Tag("cobc")
@Tag("slow")
class VerifierPerformanceTest {

    private static final Duration LIMIT = Duration.ofSeconds(30);

    @Test
    void everySampleVerifiesWithinThirtySeconds() throws IOException {
        CobcAvailability.assumeCobc();
        Verifier verifier = new Verifier(VerifySupport.runtimeEntry(), Verifier.defaultCobc());
        // The first verification of a JVM also warms up javac and the class loading of the checker; it is
        // measured like the others, because a user's first request pays for it too.
        List<String> rows = new ArrayList<>();
        rows.add("| Sample | Verdict | Total ms | cobc compile ms | javac ms | COBOL runs ms | Java runs ms | CPUs |");
        rows.add("|---|---|---|---|---|---|---|---|");
        List<String> slow = new ArrayList<>();
        for (Path sample : VerifySupport.samples()) {
            long start = System.nanoTime();
            VerificationReport report = verifier.verify(SampleFiles.read(sample),
                    VerifyOptions.defaults().withSeed(2024L));
            Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
            Timings t = report.timings();
            rows.add("| " + sample.getFileName() + " | " + report.verdict() + " | " + elapsed.toMillis() + " | "
                    + t.cobcCompileMillis() + " | " + t.javaCompileMillis() + " | " + t.cobolRunsMillis() + " | "
                    + t.javaRunsMillis() + " | " + Runtime.getRuntime().availableProcessors() + " |");
            assertThat(report.verdict()).as("%s: %s", sample.getFileName(), report.message()).isEqualTo(Verdict.PASSED);
            assertThat(report.runsExecuted()).isEqualTo(100);
            if (elapsed.compareTo(LIMIT) >= 0) {
                slow.add(sample.getFileName() + " took " + elapsed.toSeconds() + " s");
            }
        }
        Path out = Path.of("target", "verify-timings.md");
        Files.createDirectories(out.getParent());
        Files.write(out, rows);
        System.out.println(String.join("\n", rows));
        assertThat(slow).as("samples that need 30 s or more").isEmpty();
    }
}
