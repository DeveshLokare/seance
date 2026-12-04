package dev.seance.core.translate;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import dev.seance.core.RepoPaths;
import dev.seance.core.Seance;
import dev.seance.core.samples.SampleFiles;

/**
 * The Java generated for each sample equals the committed golden file. This pins determinism across
 * JVMs and makes any change to the generated layout visible in review. Regenerate with
 * {@code -Dseance.updateGolden=true}.
 */
class GoldenFileTest {

    static List<Path> samples() {
        return SampleFiles.cblFiles();
    }

    private static Path golden(Path sample) {
        String name = sample.getFileName().toString().replace(".cbl", ".java");
        return RepoPaths.root().resolve("seance-core/src/test/resources/golden").resolve(name);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("samples")
    void generatedJavaMatchesTheGoldenFile(Path sample) throws IOException {
        String actual = Seance.translate(Files.readString(sample, StandardCharsets.UTF_8)).javaSource();
        Path file = golden(sample);
        if (Boolean.getBoolean("seance.updateGolden")) {
            Files.createDirectories(file.getParent());
            Files.writeString(file, actual, StandardCharsets.UTF_8);
        }
        Assumptions.assumeTrue(Files.exists(file), "no golden file yet: " + file);
        assertThat(actual).isEqualTo(Files.readString(file, StandardCharsets.UTF_8));
        assertThat(actual).doesNotContain("\r");
    }
}
