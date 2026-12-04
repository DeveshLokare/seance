package dev.seance.web.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.seance.core.verify.VerifyOptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RequestReaderTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static JsonNode json(String text) throws Exception {
        return JSON.readTree(text);
    }

    @Test
    void sourceIsRead() throws Exception {
        assertThat(RequestReader.source(json("{\"source\":\"X\",\"other\":1}"))).isEqualTo("X");
        assertThat(RequestReader.source(json("{\"source\":\"\"}"))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "[]", "\"x\"", "{\"source\":1}", "{\"source\":null}", "{\"source\":[\"a\"]}",
            "{\"source\":{}}", "{\"source\":true}"})
    void sourceMustBeAStringInAnObject(String body) throws Exception {
        assertThatThrownBy(() -> RequestReader.source(json(body)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Request body must be a JSON object with a string \"source\" field");
    }

    @Test
    void nullBodyIsRejected() {
        assertThatThrownBy(() -> RequestReader.source(null)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void runsDefaultsAndBounds() throws Exception {
        assertThat(RequestReader.runs(json("{}"))).isEqualTo(VerifyOptions.DEFAULT_RUNS);
        assertThat(RequestReader.runs(json("{\"runs\":1}"))).isEqualTo(1);
        assertThat(RequestReader.runs(json("{\"runs\":200}"))).isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "201", "1.5", "\"10\"", "2147483648", "-1", "null", "true", "1e2",
            "99999999999999999999"})
    void badRunsAreRejectedNamingTheFieldAndRange(String value) throws Exception {
        assertThatThrownBy(() -> RequestReader.runs(json("{\"runs\":" + value + "}")))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("\"runs\" must be an integer from 1 to 200");
    }

    @Test
    void seedIsOptionalAndCoversTheLongRange() throws Exception {
        assertThat(RequestReader.seed(json("{}"))).isEmpty();
        assertThat(RequestReader.seed(json("{\"seed\":\"42\"}"))).hasValue(42);
        assertThat(RequestReader.seed(json("{\"seed\":\"-9223372036854775808\"}"))).hasValue(Long.MIN_VALUE);
        assertThat(RequestReader.seed(json("{\"seed\":\"9223372036854775807\"}"))).hasValue(Long.MAX_VALUE);
        assertThat(RequestReader.seed(json("{\"seed\":\"007\"}"))).hasValue(7);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"9223372036854775808\"", "\"-9223372036854775809\"", "42", "\"+5\"",
            "\"12345678901234567890\"", "\"\"", "\"1.5\"", "\" 5\"", "null", "\"0x10\""})
    void badSeedsAreRejectedNamingTheFieldAndRange(String value) throws Exception {
        assertThatThrownBy(() -> RequestReader.seed(json("{\"seed\":" + value + "}")))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("\"seed\" must be a decimal string of a signed 64-bit integer "
                        + "(-9223372036854775808 to 9223372036854775807)");
    }
}
