package dev.seance.web.api;

import static dev.seance.web.api.ApiTestSupport.assertErrorBody;
import static dev.seance.web.api.ApiTestSupport.body;
import static dev.seance.web.api.ApiTestSupport.sample;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.seance.core.Seance;
import dev.seance.core.verify.JavaMutator;
import dev.seance.core.verify.Verdict;
import dev.seance.core.verify.Verifier;
import dev.seance.core.verify.VerifyOptions;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
class HauntApiTest {

    /** ACCEPT and DISPLAY only: no arithmetic, decimal literal or comparison to mutate. */
    static final String NOTHING_TO_HAUNT = String.join("\n",
            "       IDENTIFICATION DIVISION.",
            "       PROGRAM-ID. ECHO.",
            "       DATA DIVISION.",
            "       WORKING-STORAGE SECTION.",
            "       77 N PIC 9(3).",
            "       PROCEDURE DIVISION.",
            "           ACCEPT N.",
            "           DISPLAY N.",
            "           STOP RUN.") + "\n";

    @Autowired
    MockMvc mvc;

    @MockBean
    Verifier verifier;

    @BeforeEach
    void setUp() {
        when(verifier.verifyMutant(anyString(), any(), any())).thenReturn(VerifyApiTest.report(Verdict.FAILED, "x"));
    }

    private MvcResult haunt(String json) throws Exception {
        return mvc.perform(post("/api/haunt").contentType(MediaType.APPLICATION_JSON).content(json)).andReturn();
    }

    static String json(String source, String extra) {
        ObjectNode node = ApiTestSupport.JSON.createObjectNode();
        node.put("source", source);
        String text = node.toString();
        return extra.isEmpty() ? text : text.substring(0, text.length() - 1) + "," + extra + "}";
    }

    @Test
    void javaFromTheClientIsRefusedBeforeTranslation() throws Exception {
        for (String extra : List.of("\"java\":\"class X {}\"", "\"javaSource\":\"x\"", "\"mutant\":{}",
                "\"java\":null", "\"JAVA\":\"\"", "\"runs\":5,\"java\":\"\"")) {
            try (MockedStatic<Seance> seance = Mockito.mockStatic(Seance.class)) {
                MvcResult result = haunt(json(sample("payroll"), extra));
                assertThat(result.getResponse().getStatus()).as(extra).isEqualTo(400);
                String name = extra.replaceFirst("^.*\"(java|javaSource|mutant|JAVA)\".*$", "$1");
                assertThat(assertErrorBody(result).get("error").textValue()).as(extra)
                        .isEqualTo("Unknown field \"" + name + "\"; /api/haunt accepts only \"source\", \"runs\" and \"seed\"");
                seance.verifyNoInteractions();
            }
        }
        verifyNoInteractions(verifier);
    }

    @Test
    void longOrOddFieldNamesAreCutAndEscaped() throws Exception {
        MvcResult result = haunt("{\"source\":\"x\",\"" + "j".repeat(100) + "\\u0007\":1}");
        String error = assertErrorBody(result).get("error").textValue();
        assertThat(error).contains("j".repeat(64) + "...").doesNotContain("j".repeat(65)).doesNotContain("\u0007");
    }

    @Test
    void aProgramWithNoMutationSiteGives422WithoutTheVerifier() throws Exception {
        MvcResult result = haunt(json(NOTHING_TO_HAUNT, ""));
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        JsonNode error = assertErrorBody(result);
        assertThat(error.get("error").textValue()).isEqualTo(NothingToHauntException.MESSAGE);
        assertThat(error.get("line").intValue()).isZero();
        verifyNoInteractions(verifier);
    }

    @Test
    void sameLimitsAndErrorsAsVerify() throws Exception {
        MvcResult big = haunt(json("A".repeat(51_201), ""));
        assertThat(big.getResponse().getStatus()).isEqualTo(413);
        MvcResult runs = haunt(json(sample("payroll"), "\"runs\":201"));
        assertThat(runs.getResponse().getStatus()).isEqualTo(400);
        assertThat(assertErrorBody(runs).get("error").textValue()).isEqualTo(RequestReader.RUNS_MESSAGE);
        MvcResult seed = haunt(json(sample("payroll"), "\"seed\":7"));
        assertThat(assertErrorBody(seed).get("error").textValue()).isEqualTo(RequestReader.SEED_MESSAGE);
        MvcResult unsupported = haunt(json(ApiTestSupport.spliced("payroll", "CALL \"SYSTEM\" USING WS-CMD"), ""));
        assertThat(unsupported.getResponse().getStatus()).isEqualTo(422);
        assertThat(assertErrorBody(unsupported).get("error").textValue()).contains("CALL");
        MvcResult malformed = haunt("{");
        assertThat(malformed.getResponse().getStatus()).isEqualTo(400);
        verifyNoInteractions(verifier);
    }

    @Test
    void busyGives429() throws Exception {
        when(verifier.verifyMutant(anyString(), any(), any())).thenReturn(VerifyApiTest.report(Verdict.BUSY, "b"));
        MvcResult result = haunt(json(sample("payroll"), ""));
        assertThat(result.getResponse().getStatus()).isEqualTo(429);
        assertThat(result.getResponse().getHeader("Retry-After")).isEqualTo("5");
    }

    @Test
    void theResponseCarriesTheMutationAndTheSeed() throws Exception {
        String source = sample("payroll");
        MvcResult result = haunt(json(source, "\"runs\":20,\"seed\":\"42\""));
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode body = body(result);
        JsonNode mutation = body.get("mutation");
        ArgumentCaptor<VerifyOptions> options = ArgumentCaptor.forClass(VerifyOptions.class);
        ArgumentCaptor<JavaMutator.Mutant> mutant = ArgumentCaptor.forClass(JavaMutator.Mutant.class);
        verify(verifier).verifyMutant(Mockito.eq(source), options.capture(), mutant.capture());
        assertThat(options.getValue().runs()).isEqualTo(20);
        assertThat(options.getValue().seed()).hasValue(42);
        String[] java = Seance.translate(source).javaSource().split("\n", -1);
        assertThat(mutation.get("operator").textValue()).isEqualTo(mutant.getValue().operator().name());
        assertThat(mutation.get("line").intValue()).isEqualTo(mutant.getValue().line());
        assertThat(mutation.get("original").textValue()).isEqualTo(java[mutant.getValue().line() - 1]);
        assertThat(mutation.get("mutated").textValue()).isNotEqualTo(mutation.get("original").textValue())
                .isEqualTo(mutant.getValue().source().split("\n", -1)[mutant.getValue().line() - 1]);
        assertThat(JavaMutator.all(String.join("\n", java))).contains(mutant.getValue());
    }

    @Test
    void theSameSeedSelectsTheSameMutantAndSeedsReachSeveral() throws Exception {
        String source = sample("tax-calculator");
        ArgumentCaptor<JavaMutator.Mutant> mutant = ArgumentCaptor.forClass(JavaMutator.Mutant.class);
        haunt(json(source, "\"seed\":\"123\""));
        haunt(json(source, "\"seed\":\"123\""));
        Set<JavaMutator.Mutant> distinct = new HashSet<>();
        for (int seed = 0; seed < 20; seed++) {
            haunt(json(source, "\"seed\":\"" + seed + "\""));
        }
        verify(verifier, Mockito.times(22)).verifyMutant(anyString(), any(), mutant.capture());
        List<JavaMutator.Mutant> all = mutant.getAllValues();
        assertThat(all.get(0)).isEqualTo(all.get(1));
        distinct.addAll(all.subList(2, all.size()));
        assertThat(distinct).hasSizeGreaterThan(1);
    }

    @Test
    void anAbsentSeedIsDrawnAndReturned() throws Exception {
        JsonNode body = body(haunt(json(sample("payroll"), "")));
        assertThat(body.get("seed").isTextual()).isTrue();
        assertThat(body.has("mutation")).isTrue();
    }

    @Test
    void verifyResponsesHaveNoMutationField() throws Exception {
        when(verifier.verify(anyString(), any())).thenReturn(VerifyApiTest.report(Verdict.PASSED, "ok"));
        MvcResult result = mvc.perform(post("/api/verify").contentType(MediaType.APPLICATION_JSON)
                .content(json(sample("payroll"), ""))).andReturn();
        assertThat(body(result).has("mutation")).isFalse();
    }
}
