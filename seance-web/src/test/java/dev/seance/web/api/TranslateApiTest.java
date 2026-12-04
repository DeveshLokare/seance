package dev.seance.web.api;

import static dev.seance.web.api.ApiTestSupport.JSON;
import static dev.seance.web.api.ApiTestSupport.assertErrorBody;
import static dev.seance.web.api.ApiTestSupport.body;
import static dev.seance.web.api.ApiTestSupport.sample;
import static dev.seance.web.api.ApiTestSupport.sourceBody;
import static dev.seance.web.api.ApiTestSupport.spliced;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.anyString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import dev.seance.core.Seance;
import dev.seance.core.SeanceException;
import dev.seance.core.TranslationException;
import dev.seance.core.TranslationResult;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = {"seance.llm.api-key=", "seance.runtime-jar=", "seance.rate-limit-per-minute=10000"})
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class TranslateApiTest {

    @Autowired
    MockMvc mvc;

    private MvcResult translate(String json) throws Exception {
        return mvc.perform(post("/api/translate").contentType(MediaType.APPLICATION_JSON).content(json))
                .andReturn();
    }

    @Test
    void translatesASampleWithNamesInNameMapOrder() throws Exception {
        String source = sample("payroll");
        TranslationResult expected = Seance.translate(source);
        MvcResult result = translate(sourceBody(source));
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode body = body(result);
        List<String> fields = new ArrayList<>();
        body.fieldNames().forEachRemaining(fields::add);
        assertThat(fields).containsExactly("java", "className", "warnings", "names");
        assertThat(body.get("java").textValue()).isEqualTo(expected.javaSource());
        assertThat(body.get("className").textValue()).isEqualTo(expected.className());
        assertThat(JSON.convertValue(body.get("warnings"), new TypeReference<List<String>>() { }))
                .isEqualTo(expected.warnings());
        LinkedHashMap<String, String> names = JSON.convertValue(body.get("names"),
                new TypeReference<LinkedHashMap<String, String>>() { });
        assertThat(names).containsExactlyEntriesOf(expected.nameMap());
    }

    @Test
    void classNameIsTheDeclaredClassOfEverySample() throws Exception {
        // The UI names the downloaded file <className>.java, which javac requires for a public class.
        for (String id : dev.seance.core.samples.SampleFiles.REQUIRED) {
            JsonNode body = body(translate(sourceBody(sample(id))));
            String className = body.get("className").textValue();
            assertThat(className).as(id).matches("[A-Z][A-Za-z0-9]*");
            assertThat(body.get("java").textValue()).as(id).contains("public final class " + className + " ");
        }
    }

    @Test
    void unsupportedConstructGives422WithLineAndColumn() throws Exception {
        String source = spliced("payroll", "EVALUATE TRUE WHEN OTHER CONTINUE END-EVALUATE");
        SeanceException expected = catchThrowableOfType(SeanceException.class, () -> Seance.translate(source));
        MvcResult result = translate(sourceBody(source));
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        JsonNode body = assertErrorBody(result);
        assertThat(body.get("error").textValue()).isEqualTo(expected.getMessage()).contains("EVALUATE");
        assertThat(body.get("line").intValue()).isEqualTo(expected.line()).isPositive();
        assertThat(body.get("column").intValue()).isEqualTo(expected.column()).isPositive();
    }

    @Test
    void oversizedSourceGives413WithoutCallingTheTranslator() throws Exception {
        try (MockedStatic<Seance> seance = Mockito.mockStatic(Seance.class)) {
            MvcResult result = translate(sourceBody("A".repeat(51_201)));
            assertThat(result.getResponse().getStatus()).isEqualTo(413);
            assertThat(assertErrorBody(result).get("error").textValue())
                    .isEqualTo("Source is 51,201 bytes; the limit is 50 KB (51,200 bytes)");
            seance.verifyNoInteractions();
        }
    }

    @Test
    void bodyOverTheLimitGives413() throws Exception {
        MvcResult result = translate(sourceBody("A".repeat(140_000)));
        assertThat(result.getResponse().getStatus()).isEqualTo(413);
        assertThat(assertErrorBody(result).get("error").textValue()).isEqualTo("Request body is larger than 128 KB");
    }

    @Test
    void malformedOrMissingSourceGives400() throws Exception {
        for (String json : List.of("{", "", "null", "[]", "{}", "{\"source\":12}", "{\"source\":null}",
                "{\"src\":\"x\"}")) {
            MvcResult result = translate(json);
            assertThat(result.getResponse().getStatus()).as(json).isEqualTo(400);
            assertThat(assertErrorBody(result).get("error").textValue())
                    .isEqualTo("Request body must be a JSON object with a string \"source\" field");
        }
    }

    @Test
    void wrongContentTypeGives415() throws Exception {
        MvcResult result = mvc.perform(post("/api/translate").contentType(MediaType.TEXT_PLAIN).content("x"))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(415);
        assertThat(assertErrorBody(result).get("error").textValue())
                .isEqualTo("Content-Type must be application/json");
    }

    @Test
    void wrongMethodGives405AndUnknownPathGives404() throws Exception {
        MvcResult get = mvc.perform(get("/api/translate")).andReturn();
        assertThat(get.getResponse().getStatus()).isEqualTo(405);
        assertThat(assertErrorBody(get).get("error").textValue()).isEqualTo("Method GET is not allowed here");
        MvcResult putResult = mvc.perform(put("/api/samples")).andReturn();
        assertThat(putResult.getResponse().getStatus()).isEqualTo(405);
        assertErrorBody(putResult);

        MvcResult missing = mvc.perform(get("/api/nothing-here")).andReturn();
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        assertThat(assertErrorBody(missing).get("error").textValue()).isEqualTo("Not found");
    }

    @Test
    void unexpectedExceptionGives500WithFixedTextAndALoggedStackTrace(CapturedOutput output) throws Exception {
        try (MockedStatic<Seance> seance = Mockito.mockStatic(Seance.class)) {
            seance.when(() -> Seance.translate(anyString()))
                    .thenThrow(new IllegalStateException("boom at C:\\secret\\path /etc/secret"));
            MvcResult result = translate(sourceBody("X"));
            assertThat(result.getResponse().getStatus()).isEqualTo(500);
            JsonNode body = assertErrorBody(result);
            assertThat(body.get("error").textValue()).isEqualTo("Something went wrong on our side. Please try again.");
            assertThat(result.getResponse().getContentAsString()).doesNotContain("boom", "secret");
        }
        assertThat(output.getOut() + output.getErr())
                .contains("java.lang.IllegalStateException: boom")
                .contains("at dev.seance.web.api.TranslateController");
    }

    @Test
    void internalTranslatorErrorHidesTheCause(CapturedOutput output) throws Exception {
        try (MockedStatic<Seance> seance = Mockito.mockStatic(Seance.class)) {
            seance.when(() -> Seance.translate(anyString())).thenThrow(new TranslationException(
                    "Internal error while translating the statement at line 7: java.lang.NullPointerException",
                    7, 12, new NullPointerException("inner detail")));
            MvcResult result = translate(sourceBody("X"));
            assertThat(result.getResponse().getStatus()).isEqualTo(422);
            JsonNode body = assertErrorBody(result);
            assertThat(body.get("error").textValue())
                    .isEqualTo("Internal error while translating the statement at line 7");
            assertThat(body.get("line").intValue()).isEqualTo(7);
            assertThat(body.get("column").intValue()).isEqualTo(12);
        }
        assertThat(output.getOut() + output.getErr()).contains("inner detail");
    }

    @Test
    void errorBodiesLeakNoInternals() throws Exception {
        List<MvcResult> results = new ArrayList<>();
        results.add(translate("{"));
        results.add(translate(sourceBody("A".repeat(51_201))));
        results.add(translate(sourceBody(spliced("payroll", "CALL \"SYSTEM\" USING WS-CMD"))));
        results.add(translate(sourceBody("not cobol at all")));
        results.add(mvc.perform(get("/api/translate")).andReturn());
        results.add(mvc.perform(get("/api/samples/../../etc/passwd")).andReturn());
        results.add(mvc.perform(get("/api/samples/NOPE")).andReturn());
        results.add(mvc.perform(post("/api/translate").contentType(MediaType.TEXT_PLAIN).content("x")).andReturn());
        try (MockedStatic<Seance> seance = Mockito.mockStatic(Seance.class)) {
            seance.when(() -> Seance.translate(anyString())).thenThrow(new RuntimeException("/opt/x C:\\y"));
            results.add(translate(sourceBody("X")));
        }
        for (MvcResult result : results) {
            String text = result.getResponse().getContentAsString();
            assertErrorBody(result);
            assertThat(text).doesNotContain("Exception", "\\\\", "at dev.seance", "/opt", "/etc", "C:\\");
            assertThat(text).doesNotContainPattern("(^|[\\s\"(])/[A-Za-z]");
        }
    }

    @Test
    void submittedSourceIsLoggedAsHashAndLengthOnly(CapturedOutput output) throws Exception {
        String source = sample("payroll").replace("PAYROLL", "LOGMARKER");
        translate(sourceBody(source));
        translate(sourceBody(source + "LOGMARKER-BROKEN"));
        String log = output.getOut() + output.getErr();
        assertThat(log).contains("sha256=").doesNotContain("LOGMARKER");
    }
}
