package dev.seance.web.llm;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.seance.core.RepoPaths;
import dev.seance.core.Seance;
import dev.seance.core.explain.Explanation;
import dev.seance.core.explain.ExplanationRequest;
import dev.seance.core.explain.ExplanationResult;
import dev.seance.core.samples.SampleFiles;
import dev.seance.web.TestApp;
import dev.seance.web.service.Hashes;
import dev.seance.web.service.SampleCatalog;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The committed Sample_Explanations, the regeneration tool, and the no-key offline path. */
class SampleExplanationFilesTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void everySampleHasAValidExplanationFile() throws IOException {
        List<Path> samples = SampleFiles.cblFiles();
        assertThat(samples).hasSizeGreaterThanOrEqualTo(6);
        for (Path cbl : samples) {
            String id = SampleFiles.baseName(cbl);
            Path file = cbl.resolveSibling(id + ".explain.json");
            assertThat(file).as(id).exists();
            SampleCatalog.SampleExplanationFile stored = JSON.readValue(
                    Files.readString(file, StandardCharsets.UTF_8), SampleCatalog.SampleExplanationFile.class);
            String source = SampleFiles.read(cbl);
            assertThat(stored.sourceSha256()).as(id + " hash").isEqualTo(Hashes.normalizedSha256(source));
            Explanation e = new Explanation(stored.summary(), stored.paragraphs(), stored.nameSuggestions());
            assertThat(ExplanationLimits.satisfies(e)).as(id + " limits").isTrue();
            ExplanationRequest request = ExplanationRequest.of(source, Seance.translate(source));
            assertThat(ExplanationLimits.groundedIn(e, request)).as(id + " names exist in the program").isTrue();
        }
    }

    @Test
    void withoutAKeySamplesTranslateVerifyAndExplanationsAllWork() throws Exception {
        try (TestApp app = TestApp.start()) {
            HttpResponse<String> list = app.get("/api/samples");
            assertThat(list.statusCode()).isEqualTo(200);
            JsonNode samples = JSON.readTree(list.body());
            assertThat(samples.size()).isGreaterThanOrEqualTo(6);
            for (JsonNode sample : samples) {
                String id = sample.get("id").textValue();
                String source = JSON.readTree(app.get("/api/samples/" + id).body()).get("source").textValue();
                String body = JSON.writeValueAsString(Map.of("source", source));
                assertThat(JSON.readTree(app.post("/api/translate", body).body()).get("java").textValue())
                        .as(id).isNotEmpty();
                JsonNode explain = JSON.readTree(app.post("/api/explain", body).body());
                assertThat(explain.get("status").textValue()).as(id).isEqualTo("OK");
                assertThat(explain.get("origin").textValue()).as(id).isEqualTo("sample");
            }
            String first = JSON.readTree(app.get("/api/samples/" + samples.get(0).get("id").textValue()).body())
                    .get("source").textValue();
            HttpResponse<String> verify = app.post("/api/verify",
                    JSON.writeValueAsString(Map.of("source", first, "runs", 1)));
            assertThat(verify.statusCode()).isIn(200, 429);
            if (verify.statusCode() == 200) {
                JsonNode report = JSON.readTree(verify.body());
                assertThat(report.get("verdict").textValue()).isIn("PASSED", "FAILED", "INCONCLUSIVE", "UNAVAILABLE");
                assertThat(report.has("seed") && report.get("seed").isTextual()).isTrue();
            }
        }
    }

    @Test
    void regenerationNeedsAKeyAndSendsNothingWithoutIt(@TempDir Path dir) {
        assertThat(RegenerateExplanations.run(dir, Map.of(), null)).isEqualTo(2);
        assertThat(RegenerateExplanations.run(dir, Map.of("SEANCE_LLM_API_KEY", "  "), null)).isEqualTo(2);
    }

    @Test
    void regenerationWritesFilesAndKeepsOldOnesOnFailure(@TempDir Path dir) throws IOException {
        Path samples = RepoPaths.samples();
        Files.copy(samples.resolve("payroll.cbl"), dir.resolve("payroll.cbl"));
        Files.copy(samples.resolve("simple-interest.cbl"), dir.resolve("simple-interest.cbl"));
        Files.writeString(dir.resolve("simple-interest.explain.json"), "OLD");
        int status = RegenerateExplanations.run(dir, Map.of(), request -> request.paragraphNames().contains("MAIN-PARA")
                && request.cobolSource().contains("PAYROLL")
                ? new ExplanationResult.Explained(new Explanation("Fresh.", List.of(), new LinkedHashMap<>()))
                : new ExplanationResult.Unavailable());
        assertThat(status).isEqualTo(1);
        JsonNode written = JSON.readTree(Files.readString(dir.resolve("payroll.explain.json")));
        assertThat(written.get("summary").textValue()).isEqualTo("Fresh.");
        assertThat(written.get("sourceSha256").textValue())
                .isEqualTo(Hashes.normalizedSha256(Files.readString(dir.resolve("payroll.cbl"))));
        assertThat(Files.readString(dir.resolve("simple-interest.explain.json"))).isEqualTo("OLD");
    }

    @Test
    void noTestCallsTheRegenerationMain() throws IOException {
        Path tests = RepoPaths.root().resolve("seance-web/src/test/java");
        try (Stream<Path> files = Files.walk(tests)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                String text = Files.readString(file);
                assertThat(text).as(file.getFileName().toString()).doesNotContain("RegenerateExplanations" + ".main(");
            }
        }
    }
}
