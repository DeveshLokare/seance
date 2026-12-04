package dev.seance.core.translate;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import dev.seance.core.Seance;
import dev.seance.core.TranslationResult;
import dev.seance.core.samples.SampleFiles;

/** Every sample translates, compiles, and runs to completion on a fixed input (one line per ACCEPT). */
class SampleTranslationTest {

    /**
     * Inputs fit the receiving field: ACCEPT cuts a line to the number of digits of its PIC, so a value
     * such as {@code 42.5} into {@code PIC 99V9} (three characters) would lose its last digit.
     */
    static final Map<String, String> INPUTS = Map.of(
            "simple-interest", "10000.00\n5.50\n3\n",
            "compound-interest", "5000.00\n4.50\n5\n",
            "payroll", "ALICE\n45\n12.50\n",
            "grade-calculator", "85\n92\n78\n",
            "savings-goal", "1000.00\n100.00\n6.00\n",
            "tax-calculator", "50000.00\n2\n");

    static List<Path> samples() {
        return SampleFiles.cblFiles();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("samples")
    void translatesCompilesAndRuns(Path sample) throws Exception {
        String name = sample.getFileName().toString().replace(".cbl", "");
        assertThat(INPUTS).as("an input for sample " + name).containsKey(name);
        String cobol = Files.readString(sample, StandardCharsets.UTF_8);
        TranslationResult translated = Seance.translate(cobol);
        String output = RunHarness.run(translated, INPUTS.get(name).getBytes(StandardCharsets.ISO_8859_1));
        assertThat(output).as("output of " + name).isNotBlank();
    }
}
