package dev.seance.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.seance.core.CobcAvailability;
import dev.seance.core.samples.SampleFiles;
import dev.seance.web.llm.FakeOpenRouter;
import dev.seance.web.llm.FakeOpenRouterConfig;
import dev.seance.web.llm.ModelList;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Every Bundled_Sample through the real API: translate, verify with 100 runs against GnuCOBOL, and explain;
 * plus one non-sample program explained by the model through the Fake_OpenRouter.
 */
@Tag("cobc")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(FakeOpenRouterConfig.class)
class EndToEndTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static FakeOpenRouter fake;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("seance.runtime-jar", () -> TestApp.runtimeEntry().toString());
        registry.add("seance.rate-limit-per-minute", () -> "10000");
        registry.add("seance.llm.api-key", () -> "");
    }

    @BeforeAll
    static void startFake() {
        fake = new FakeOpenRouter();
        FakeOpenRouterConfig.ENDPOINT.set(fake.uri());
        FakeOpenRouterConfig.MODELS.set(ModelList.parse(null, null));
    }

    @AfterAll
    static void stopFake() {
        if (fake != null) {
            fake.close();
        }
    }

    @BeforeEach
    void needsCobc() {
        CobcAvailability.assumeCobc();
    }

    JsonNode post(String path, Object body) throws Exception {
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body), StandardCharsets.UTF_8))
                        .timeout(Duration.ofSeconds(120)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(response.statusCode()).as(path + ": " + response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    static java.util.List<Path> samples() {
        return SampleFiles.cblFiles();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("samples")
    void everySampleTranslatesVerifiesAndExplains(Path cbl) throws Exception {
        String source = SampleFiles.read(cbl);
        assertThat(post("/api/translate", Map.of("source", source)).get("java").textValue()).isNotEmpty();
        JsonNode report = post("/api/verify", Map.of("source", source, "runs", 100));
        assertThat(report.get("verdict").textValue()).as(report.toString()).isEqualTo("PASSED");
        assertThat(report.get("runsMatched").intValue()).isEqualTo(100);
        JsonNode explain = post("/api/explain", Map.of("source", source));
        assertThat(explain.get("status").textValue()).isEqualTo("OK");
        assertThat(explain.get("origin").textValue()).isEqualTo("sample");
    }

    @Test
    void aNonSampleProgramIsExplainedByTheModel() throws Exception {
        fake.reply(body -> FakeOpenRouter.Reply.json(200, FakeOpenRouter.completion(
                "{\"summary\": \"End-to-end explanation.\", \"paragraphs\": [{\"name\": \"MAIN-PARA\", "
                        + "\"explanation\": \"Runs it.\"}]}")));
        String source = SampleFiles.read(SampleFiles.cblFiles().get(0).resolveSibling("payroll.cbl"))
                .replace("'EMPLOYEE NAME: '", "'END TO END NAME: '");
        JsonNode explain = post("/api/explain", Map.of("source", source));
        assertThat(explain.get("status").textValue()).isEqualTo("OK");
        assertThat(explain.get("origin").textValue()).isEqualTo("model");
        assertThat(explain.get("summary").textValue()).isEqualTo("End-to-end explanation.");
        assertThat(fake.requests()).isNotEmpty();
    }
}
