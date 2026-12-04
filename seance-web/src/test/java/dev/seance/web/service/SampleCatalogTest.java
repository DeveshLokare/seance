package dev.seance.web.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.web.api.ApiTestSupport;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

@ExtendWith(OutputCaptureExtension.class)
class SampleCatalogTest {

    static final String SOURCE = ApiTestSupport.sample("simple-interest");

    static SampleCatalog catalog(Path dir) {
        return new SampleCatalog(new PathMatchingResourcePatternResolver(), dir.toUri().toString());
    }

    static void write(Path dir, String name, String text) throws IOException {
        Files.writeString(dir.resolve(name), text, StandardCharsets.UTF_8);
    }

    static String explanation(String hash, String summary) {
        return "{\"sourceSha256\":\"" + hash + "\",\"summary\":\"" + summary + "\",\"paragraphs\":"
                + "[{\"name\":\"MAIN-PARA\",\"explanation\":\"x\"}],\"nameSuggestions\":{\"WS-RATE\":\"rate\"}}";
    }

    @Test
    void aGoodFileIsServedByTheNormalizedHash(@TempDir Path dir) throws IOException {
        write(dir, "one.cbl", SOURCE);
        write(dir, "one.md", "# One\n\nThe first.\n");
        write(dir, "one.explain.json", explanation(Hashes.normalizedSha256(SOURCE), "Good."));
        SampleCatalog catalog = catalog(dir);
        assertThat(catalog.list()).singleElement().satisfies(s -> {
            assertThat(s.title()).isEqualTo("One");
            assertThat(s.description()).isEqualTo("The first.");
        });
        assertThat(catalog.explanationFor(Hashes.normalizedSha256(SOURCE.replace("\n", "\r\n"))))
                .hasValueSatisfying(e -> assertThat(e.summary()).isEqualTo("Good."));
    }

    @Test
    void aWrongHashIsIgnoredWithAWarning(@TempDir Path dir, CapturedOutput output) throws IOException {
        write(dir, "two.cbl", SOURCE);
        write(dir, "two.explain.json", explanation("0".repeat(64), "Stale."));
        assertThat(catalog(dir).explanationFor(Hashes.normalizedSha256(SOURCE))).isEmpty();
        assertThat(output.getAll()).contains("WARN").contains("two.explain.json").contains("sourceSha256");
    }

    @Test
    void anOversizedFieldIsIgnoredWithAWarning(@TempDir Path dir, CapturedOutput output) throws IOException {
        write(dir, "three.cbl", SOURCE);
        write(dir, "three.explain.json", explanation(Hashes.normalizedSha256(SOURCE), "s".repeat(2001)));
        assertThat(catalog(dir).explanationFor(Hashes.normalizedSha256(SOURCE))).isEmpty();
        assertThat(output.getAll()).contains("three.explain.json").contains("limits");
    }

    @Test
    void anUnreadableFileIsIgnoredWithAWarning(@TempDir Path dir, CapturedOutput output) throws IOException {
        write(dir, "four.cbl", SOURCE);
        write(dir, "four.explain.json", "{ this is not json");
        SampleCatalog catalog = catalog(dir);
        assertThat(catalog.explanationFor(Hashes.normalizedSha256(SOURCE))).isEmpty();
        assertThat(catalog.list()).hasSize(1);
        assertThat(output.getAll()).contains("WARN").contains("four.explain.json");
    }

    @Test
    void theBundledSamplesAllHaveTheirExplanations() {
        SampleCatalog catalog = new SampleCatalog();
        assertThat(catalog.samples()).hasSizeGreaterThanOrEqualTo(6);
        catalog.samples().values().forEach(s -> assertThat(catalog.explanationFor(Hashes.normalizedSha256(s.source())))
                .as(s.id()).isPresent());
    }
}
