package dev.seance.web.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.seance.core.RepoPaths;
import dev.seance.core.samples.SampleFiles;
import java.util.ArrayList;
import java.util.List;
import org.springframework.test.web.servlet.MvcResult;

/** Shared helpers for the API tests. */
public final class ApiTestSupport {

    public static final ObjectMapper JSON = new ObjectMapper();

    private ApiTestSupport() {
    }

    public static String sample(String id) {
        return SampleFiles.read(RepoPaths.samples().resolve(id + ".cbl"));
    }

    /** {@code {"source": source}} as JSON text. */
    public static String sourceBody(String source) {
        ObjectNode node = JSON.createObjectNode();
        node.put("source", source);
        return node.toString();
    }

    public static JsonNode body(MvcResult result) throws Exception {
        return JSON.readTree(result.getResponse().getContentAsByteArray());
    }

    /** Asserts an Error_Body: exactly {@code error} (string), {@code line} and {@code column} (integers). */
    public static JsonNode assertErrorBody(MvcResult result) throws Exception {
        assertThat(result.getResponse().getContentType()).startsWith("application/json");
        JsonNode body = body(result);
        List<String> fields = new ArrayList<>();
        body.fieldNames().forEachRemaining(fields::add);
        assertThat(fields).containsExactly("error", "line", "column");
        assertThat(body.get("error").isTextual()).isTrue();
        assertThat(body.get("line").isInt()).isTrue();
        assertThat(body.get("column").isInt()).isTrue();
        return body;
    }

    /** A Bundled_Sample with {@code statement} inserted as the first statement of the first paragraph. */
    public static String spliced(String sampleId, String statement) {
        String source = sample(sampleId).replace("\r\n", "\n");
        int procedure = source.indexOf("PROCEDURE DIVISION.");
        int lineEnd = source.indexOf('\n', procedure);
        int paragraphEnd = source.indexOf('\n', lineEnd + 1);
        return source.substring(0, paragraphEnd + 1) + "           " + statement + "\n"
                + source.substring(paragraphEnd + 1);
    }
}
