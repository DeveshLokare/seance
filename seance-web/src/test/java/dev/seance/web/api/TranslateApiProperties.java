package dev.seance.web.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.seance.core.Seance;
import dev.seance.core.SeanceException;
import dev.seance.core.TieredTries;
import dev.seance.core.TranslationResult;
import dev.seance.core.ast.Program;
import dev.seance.core.gen.ProgramArbitraries;
import dev.seance.core.gen.TextArbitraries;
import dev.seance.core.print.CobolPrinter;
import dev.seance.web.TestApp;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;
import net.jqwik.api.lifecycle.AfterContainer;
import net.jqwik.api.lifecycle.BeforeContainer;

/** Properties 1 and 6 of the web-app spec, over real HTTP against one Test_App. */
class TranslateApiProperties {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static TestApp app;

    @BeforeContainer
    static void startApp() {
        app = TestApp.start();
    }

    @AfterContainer
    static void stopApp() {
        if (app != null) {
            app.close();
        }
    }

    static final List<String> EDGE_SOURCES = List.of(
            "",
            "A".repeat(51_201),
            "A".repeat(200_000),
            "\u0000\u0001\u0002\u001f\u007f\r\n\t\b\f",
            "       IDENTIFICATION DIVISION.\n       PROGRAM-ID. \uD800X.\n",
            "\uDC00\uD800 lone surrogates \uDBFF",
            "       PROGRAM-ID. \u00e9\u00e8\u4e2d\u6587 \uD83D\uDD6F.\n",
            "\u00e9".repeat(25_601));

    @Provide
    Arbitrary<String> sources() {
        return Arbitraries.frequencyOf(
                Tuple.of(8, TextArbitraries.arbitraryText()),
                Tuple.of(2, Arbitraries.of(EDGE_SOURCES)));
    }

    // Feature: web-app, Property 1: The API never returns 500 for user input, and 422 bodies locate the error
    @Property
    @TieredTries(20)
    void translateNeverFailsWithAServerError(@ForAll("sources") String source) throws Exception {
        checkTranslateStatus(source);
    }

    @Example
    void edgeSourcesGiveClientStatuses() throws Exception {
        for (String source : EDGE_SOURCES) {
            checkTranslateStatus(source);
        }
    }

    private static void checkTranslateStatus(String source) throws Exception {
        String body = JSON.writeValueAsString(java.util.Map.of("source", source));
        HttpResponse<String> response = app.post("/api/translate", body);
        int status = response.statusCode();
        assertThat(status).isIn(200, 413, 422);
        // What the server received: the HTTP client encodes the body as UTF-8, replacing unpaired surrogates.
        String received = new String(source.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
        int bodyBytes = body.getBytes(StandardCharsets.UTF_8).length;
        if (bodyBytes > 131_072 || received.getBytes(StandardCharsets.UTF_8).length > 51_200) {
            assertThat(status).isEqualTo(413);
            return;
        }
        SeanceException expected = null;
        try {
            Seance.translate(received);
        } catch (SeanceException e) {
            expected = e;
        }
        if (expected == null) {
            assertThat(status).isEqualTo(200);
        } else {
            assertThat(status).isEqualTo(422);
            JsonNode error = JSON.readTree(response.body());
            assertThat(error.get("line").intValue()).isEqualTo(expected.line());
            assertThat(error.get("column").intValue()).isEqualTo(expected.column());
        }
    }

    @Provide
    Arbitrary<Program> programs() {
        return ProgramArbitraries.arbitraryProgram();
    }

    // Feature: web-app, Property 6: The translate endpoint matches the core exactly
    @Property
    @TieredTries(20)
    void translateMatchesTheCore(@ForAll("programs") Program program) throws Exception {
        String cobol = new CobolPrinter().print(program);
        TranslationResult expected = Seance.translate(cobol);
        HttpResponse<String> response = app.post("/api/translate",
                JSON.writeValueAsString(java.util.Map.of("source", cobol)));
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = JSON.readTree(response.body());
        assertThat(body.get("java").textValue()).isEqualTo(expected.javaSource());
        assertThat(body.get("className").textValue()).isEqualTo(expected.className());
        LinkedHashMap<String, String> names = JSON.convertValue(body.get("names"),
                new TypeReference<LinkedHashMap<String, String>>() { });
        assertThat(names).containsExactlyEntriesOf(expected.nameMap());
        List<String> warnings = JSON.convertValue(body.get("warnings"), new TypeReference<List<String>>() { });
        assertThat(warnings).isEqualTo(expected.warnings());
    }
}
