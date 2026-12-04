package dev.seance.web.api;

import static dev.seance.web.api.ApiTestSupport.assertErrorBody;
import static dev.seance.web.api.ApiTestSupport.body;
import static dev.seance.web.api.ApiTestSupport.sample;
import static dev.seance.web.api.ApiTestSupport.sourceBody;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import dev.seance.core.Seance;
import dev.seance.core.explain.Explanation;
import dev.seance.core.explain.ExplanationResult;
import dev.seance.core.explain.ExplanationService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = {"seance.llm.api-key=", "seance.runtime-jar=", "seance.rate-limit-per-minute=10000"})
@AutoConfigureMockMvc
class ExplainApiTest {

    @Autowired
    MockMvc mvc;

    @MockBean
    ExplanationService service;

    private MvcResult explain(String json) throws Exception {
        return mvc.perform(post("/api/explain").contentType(MediaType.APPLICATION_JSON).content(json)).andReturn();
    }

    static String program(String id) {
        return sample("payroll").replace("PROGRAM-ID. PAYROLL.", "PROGRAM-ID. " + id + ".");
    }

    static List<String> fields(JsonNode node) {
        List<String> out = new ArrayList<>();
        node.fieldNames().forEachRemaining(out::add);
        return out;
    }

    @Test
    void okShapeFromTheModel() throws Exception {
        LinkedHashMap<String, String> names = new LinkedHashMap<>();
        names.put("WS-HOURS", "hoursWorked");
        when(service.explain(any())).thenReturn(new ExplanationResult.Explained(new Explanation("Pays people.",
                List.of(new Explanation.Paragraph("MAIN-PARA", "Does it.")), names)));
        JsonNode json = body(explain(sourceBody(program("APIOK"))));
        assertThat(fields(json)).containsExactly("status", "message", "origin", "summary", "paragraphs",
                "nameSuggestions");
        assertThat(json.get("status").textValue()).isEqualTo("OK");
        assertThat(json.get("message").textValue()).isEmpty();
        assertThat(json.get("origin").textValue()).isEqualTo("model");
        assertThat(json.get("summary").textValue()).isEqualTo("Pays people.");
        assertThat(json.get("paragraphs").get(0).get("name").textValue()).isEqualTo("MAIN-PARA");
        assertThat(json.get("paragraphs").get(0).get("explanation").textValue()).isEqualTo("Does it.");
        assertThat(json.get("nameSuggestions").get("WS-HOURS").textValue()).isEqualTo("hoursWorked");
    }

    @Test
    void sampleExplanationNeedsNoService() throws Exception {
        JsonNode json = body(explain(sourceBody(sample("tax-calculator"))));
        assertThat(json.get("status").textValue()).isEqualTo("OK");
        assertThat(json.get("origin").textValue()).isEqualTo("sample");
        verifyNoInteractions(service);
    }

    @Test
    void unavailableAndDailyLimitShapes() throws Exception {
        when(service.explain(any())).thenReturn(new ExplanationResult.Unavailable());
        JsonNode one = body(explain(sourceBody(program("APINONE"))));
        assertThat(one.get("status").textValue()).isEqualTo("UNAVAILABLE");
        assertThat(one.get("message").textValue()).isEqualTo("Explanation unavailable");
        assertThat(one.get("origin").textValue()).isEqualTo("none");
        assertThat(one.get("summary").textValue()).isEmpty();
        assertThat(one.get("paragraphs").size()).isZero();
        assertThat(one.get("nameSuggestions").size()).isZero();

        when(service.explain(any())).thenReturn(new ExplanationResult.DailyLimitReached());
        JsonNode two = body(explain(sourceBody(program("APILIMIT"))));
        assertThat(two.get("status").textValue()).isEqualTo("DAILY_LIMIT");
        assertThat(two.get("message").textValue()).isEqualTo("Explanation unavailable (daily limit reached)");
        assertThat(two.get("origin").textValue()).isEqualTo("none");
    }

    @Test
    void untranslatableSourceGives422WithoutCallingTheService() throws Exception {
        MvcResult result = explain(sourceBody(ApiTestSupport.spliced("payroll", "CALL \"SYSTEM\" USING WS-CMD")));
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(assertErrorBody(result).get("line").intValue()).isPositive();
        verifyNoInteractions(service);
    }

    @Test
    void oversizedSourceGives413WithoutCallingTheTranslator() throws Exception {
        try (MockedStatic<Seance> seance = Mockito.mockStatic(Seance.class)) {
            MvcResult result = explain(sourceBody("A".repeat(51_201)));
            assertThat(result.getResponse().getStatus()).isEqualTo(413);
            assertErrorBody(result);
            seance.verifyNoInteractions();
        }
        verifyNoInteractions(service);
    }
}
