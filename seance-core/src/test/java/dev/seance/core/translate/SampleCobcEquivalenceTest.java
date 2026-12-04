package dev.seance.core.translate;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import dev.seance.core.CobcAvailability;
import dev.seance.core.Seance;
import dev.seance.core.probe.CobcRun;
import dev.seance.core.samples.SampleFiles;

/** An early version of the equivalence check: the Java output equals GnuCOBOL's on the same input. */
@Tag("cobc")
class SampleCobcEquivalenceTest {

    static List<Path> samples() {
        return SampleFiles.cblFiles();
    }

    @BeforeEach
    void requireCobc() {
        CobcAvailability.assumeCobc();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("samples")
    void javaOutputEqualsCobcOutput(Path sample) throws Exception {
        String name = sample.getFileName().toString().replace(".cbl", "");
        byte[] stdin = SampleTranslationTest.INPUTS.get(name).getBytes(StandardCharsets.ISO_8859_1);
        String cobol = Files.readString(sample, StandardCharsets.UTF_8);

        CobcRun.Outcome expected = CobcRun.run(cobol, stdin);
        assertThat(expected.compiled()).as("cobc compiles " + name).isTrue();
        String actual = RunHarness.run(Seance.translate(cobol), stdin);

        assertThat(actual).as("Java output of " + name).isEqualTo(expected.stdout());
    }
}
