package dev.seance.core.explain;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.RepoPaths;
import dev.seance.core.Seance;
import dev.seance.core.TranslationResult;
import dev.seance.core.samples.SampleFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class ExplanationRequestTest {

    @Test
    void paragraphNamesInSourceOrderAndNameMapInItsOrder() {
        String source = SampleFiles.read(RepoPaths.samples().resolve("tax-calculator.cbl"));
        TranslationResult translation = Seance.translate(source);
        ExplanationRequest request = ExplanationRequest.of(source, translation);
        assertThat(request.cobolSource()).isEqualTo(source);
        assertThat(request.javaSource()).isEqualTo(translation.javaSource());
        assertThat(new ArrayList<>(request.nameMap().keySet()))
                .containsExactlyElementsOf(translation.nameMap().keySet());
        assertThat(request.paragraphNames()).startsWith("MAIN-PARA").contains("READ-INPUT");
        // Every paragraph name is a key of the name map (paragraphs come after the data items there).
        assertThat(translation.nameMap().keySet()).containsAll(request.paragraphNames());
    }

    @Test
    void programWithoutParagraphsHasNone() {
        String source = """
                       IDENTIFICATION DIVISION.
                       PROGRAM-ID. NOPARA.
                       PROCEDURE DIVISION.
                           DISPLAY 'HI'
                           STOP RUN.
                """;
        ExplanationRequest request = ExplanationRequest.of(source, Seance.translate(source));
        assertThat(request.paragraphNames()).isEmpty();
    }

    @Test
    void noOpIsAlwaysUnavailable() {
        String source = SampleFiles.read(RepoPaths.samples().resolve("payroll.cbl"));
        ExplanationResult result = new NoOpExplanationService()
                .explain(ExplanationRequest.of(source, Seance.translate(source)));
        assertThat(result).isInstanceOf(ExplanationResult.Unavailable.class);
        assertThat(ExplanationResult.UNAVAILABLE_TEXT).isEqualTo("Explanation unavailable");
        assertThat(ExplanationResult.DAILY_LIMIT_TEXT).isEqualTo("Explanation unavailable (daily limit reached)");
    }

    @Test
    void explainPackageImportsNoSpringAndNoWebTypes() throws IOException {
        Path dir = RepoPaths.root().resolve("seance-core/src/main/java/dev/seance/core/explain");
        List<Path> files;
        try (Stream<Path> walk = Files.walk(dir)) {
            files = walk.filter(p -> p.toString().endsWith(".java")).toList();
        }
        assertThat(files).hasSizeGreaterThanOrEqualTo(5);
        for (Path file : files) {
            String text = Files.readString(file);
            assertThat(text).as(file.getFileName().toString())
                    .doesNotContain("org.springframework", "dev.seance.web", "OpenRouter", "openrouter");
        }
    }
}
