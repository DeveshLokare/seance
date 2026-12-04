package dev.seance.core.translate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import dev.seance.core.Seance;
import dev.seance.core.SeanceException;
import dev.seance.core.UnsupportedFeatureException;
import dev.seance.core.probe.ProbeFiles;

/**
 * Ties the runtime and the emitter to GnuCOBOL's recorded output without needing cobc at test time: every
 * probe is translated, run on its {@code .in} file, and must print its {@code .expected} file byte for
 * byte. A probe that cobc rejects must make the translator throw.
 */
class ProbeTranslationTest {

    /**
     * Division by anything but a non-zero literal inside a condition: GnuCOBOL gives inconsistent results
     * (probes N20 to N20d), so the Validator rejects these programs.
     */
    static final Set<String> DIVISION_IN_CONDITION = Set.of(
            "N20-divide-in-condition", "N20b-divide-in-until", "N20c-divide-zero-more", "N20d-divide-zero-arith");

    static List<Path> probes() {
        return ProbeFiles.cblFiles();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("probes")
    void translatedProbeReproducesRecordedOutput(Path probe) throws Exception {
        String name = ProbeFiles.name(probe);
        String cobol = Files.readString(probe, StandardCharsets.ISO_8859_1);

        if (ProbeFiles.expectsCompileError(probe)) {
            Throwable t = catchThrowable(() -> Seance.translate(cobol));
            assertThat(t).as("cobc rejects %s, so the translator must too", name).isInstanceOf(SeanceException.class);
            return;
        }
        if (DIVISION_IN_CONDITION.contains(name)) {
            Throwable t = catchThrowable(() -> Seance.translate(cobol));
            assertThat(t).as("%s divides inside a condition", name).isInstanceOf(UnsupportedFeatureException.class)
                    .hasMessageContaining("inside a condition is not supported");
            return;
        }
        String actual = RunHarness.run(Seance.translate(cobol), ProbeFiles.input(probe));
        assertThat(actual).as("output of %s", name)
                .isEqualTo(new String(ProbeFiles.expected(probe), StandardCharsets.ISO_8859_1));
    }
}
