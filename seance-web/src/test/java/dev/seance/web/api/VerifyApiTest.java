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
import dev.seance.core.UnsupportedFeatureException;
import dev.seance.core.verify.FailureDetail;
import dev.seance.core.verify.ComparisonKind;
import dev.seance.core.verify.OutcomeKind;
import dev.seance.core.verify.RunRecord;
import dev.seance.core.verify.ShrunkFailure;
import dev.seance.core.verify.Timings;
import dev.seance.core.verify.Verdict;
import dev.seance.core.verify.VerificationReport;
import dev.seance.core.verify.Verifier;
import dev.seance.core.verify.VerifyOptions;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = {"seance.llm.api-key=", "seance.runtime-jar=", "seance.rate-limit-per-minute=10000"})
@AutoConfigureMockMvc
public class VerifyApiTest {

    @Autowired
    MockMvc mvc;

    @MockBean
    Verifier verifier;

    public static VerificationReport report(Verdict verdict, String message) {
        FailureDetail failure = new FailureDetail(3, List.of("12", "AB"), "X 1\n", "X 2\n",
                OutcomeKind.COMPLETED, OutcomeKind.CRASHED, OptionalInt.of(1));
        FailureDetail kindOnly = new FailureDetail(4, List.of(), "", "", OutcomeKind.TIMEOUT,
                OutcomeKind.COMPLETED, OptionalInt.empty());
        boolean failed = verdict == Verdict.FAILED;
        return new VerificationReport(verdict, message, 50, failed ? 10 : 50, failed ? 8 : 50, failed ? 2 : 0, 0,
                -1234567890123456789L, Optional.of("cobc (GnuCOBOL) 3.2.0"), new Timings(1, 2, 3, 4, 5, 15),
                failed ? List.of(failure, kindOnly) : List.of(),
                failed ? Optional.of(new ShrunkFailure(failure, 30, 4, true)) : Optional.empty(),
                failed ? Optional.of("diag") : Optional.empty());
    }

    private MvcResult verifyCall(String json) throws Exception {
        return mvc.perform(post("/api/verify").contentType(MediaType.APPLICATION_JSON).content(json)).andReturn();
    }

    private static String request(String source, String extra) {
        ObjectNode node = ApiTestSupport.JSON.createObjectNode();
        node.put("source", source);
        String json = node.toString();
        return extra.isEmpty() ? json : json.substring(0, json.length() - 1) + "," + extra + "}";
    }

    @ParameterizedTest
    @EnumSource(value = Verdict.class, names = {"PASSED", "FAILED", "INCONCLUSIVE", "UNAVAILABLE"})
    void everyVerdictMapsTo200WithEveryField(Verdict verdict) throws Exception {
        when(verifier.verify(anyString(), any())).thenReturn(report(verdict, "Runtime not found: /opt/x"));
        MvcResult result = verifyCall(request("X", "\"runs\":50"));
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode json = body(result);
        List<String> fields = new ArrayList<>();
        json.fieldNames().forEachRemaining(fields::add);
        assertThat(fields).containsExactly("passed", "verdict", "message", "runsRequested", "runs", "runsMatched",
                "runsMismatched", "runsInconclusive", "seed", "cobcVersion", "timings", "failures", "shrunk",
                "diagnostics", "runRecords");
        assertThat(json.get("passed").booleanValue()).isEqualTo(verdict == Verdict.PASSED);
        assertThat(json.get("verdict").textValue()).isEqualTo(verdict.name());
        assertThat(json.get("seed").textValue()).isEqualTo("-1234567890123456789");
        assertThat(json.get("cobcVersion").textValue()).isEqualTo("cobc (GnuCOBOL) 3.2.0");
        assertThat(json.get("timings").get("totalMillis").longValue()).isEqualTo(15);
        assertThat(json.get("runsRequested").intValue()).isEqualTo(50);
        if (verdict == Verdict.UNAVAILABLE) {
            assertThat(json.get("message").textValue()).isEqualTo(
                    "The S\u00e9ance runtime is not available on this server, so verification cannot run.");
        }
        if (verdict == Verdict.FAILED) {
            assertThat(json.get("runs").intValue()).isEqualTo(10);
            JsonNode first = json.get("failures").get(0);
            assertThat(first.get("run").intValue()).isEqualTo(3);
            assertThat(first.get("input").toString()).isEqualTo("[\"12\",\"AB\"]");
            assertThat(first.get("expected").textValue()).isEqualTo("X 1\n");
            assertThat(first.get("actual").textValue()).isEqualTo("X 2\n");
            assertThat(first.get("expectedKind").textValue()).isEqualTo("COMPLETED");
            assertThat(first.get("actualKind").textValue()).isEqualTo("CRASHED");
            assertThat(first.get("firstDifferenceLine").intValue()).isEqualTo(1);
            assertThat(json.get("failures").get(1).get("firstDifferenceLine").isNull()).isTrue();
            JsonNode shrunk = json.get("shrunk");
            assertThat(shrunk.get("run").intValue()).isEqualTo(3);
            assertThat(shrunk.get("candidatesTried").intValue()).isEqualTo(30);
            assertThat(shrunk.get("candidatesAccepted").intValue()).isEqualTo(4);
            assertThat(shrunk.get("budgetExhausted").booleanValue()).isTrue();
            assertThat(json.get("diagnostics").textValue()).isEqualTo("diag");
        } else {
            assertThat(json.get("shrunk").isNull()).isTrue();
            assertThat(json.get("diagnostics").isNull()).isTrue();
            assertThat(json.get("failures").size()).isZero();
        }
    }

    @Test
    void runRecordsAreReturnedInOrderWithTheirDetails() throws Exception {
        RunRecord matched = new RunRecord(1, List.of("12", "AB"), RunRecord.Outcome.MATCHED, ComparisonKind.MATCH,
                Optional.of(new RunRecord.Details(OutcomeKind.COMPLETED, OutcomeKind.COMPLETED, "X 1\n",
                        Optional.empty(), false, OptionalInt.empty(), 12, 3)));
        RunRecord mismatched = new RunRecord(2, List.of("7"), RunRecord.Outcome.TIMEOUT, ComparisonKind.MISMATCH,
                Optional.of(new RunRecord.Details(OutcomeKind.COMPLETED, OutcomeKind.TIMEOUT, "A\n",
                        Optional.of(""), true, OptionalInt.of(1), 20, 5000)));
        RunRecord omitted = new RunRecord(3, List.of(), RunRecord.Outcome.MATCHED, ComparisonKind.MATCH,
                Optional.empty());
        VerificationReport base = report(Verdict.FAILED, "m");
        VerificationReport withRuns = new VerificationReport(base.verdict(), base.message(), 3, 3, 2, 1, 0,
                base.seed(), base.cobcVersion(), base.timings(), base.failures(), base.shrunk(), base.diagnostics(),
                List.of(matched, mismatched, omitted));
        when(verifier.verify(anyString(), any())).thenReturn(withRuns);

        JsonNode runs = body(verifyCall(request("X", ""))).get("runRecords");
        assertThat(runs.size()).isEqualTo(3);

        JsonNode first = runs.get(0);
        List<String> fields = new ArrayList<>();
        first.fieldNames().forEachRemaining(fields::add);
        assertThat(fields).containsExactly("index", "inputLines", "outcome", "comparison", "detailsOmitted",
                "cobolKind", "javaKind", "cobolOutput", "truncated", "cobolMillis", "javaMillis");
        assertThat(first.get("index").intValue()).isEqualTo(1);
        assertThat(first.get("inputLines").toString()).isEqualTo("[\"12\",\"AB\"]");
        assertThat(first.get("outcome").textValue()).isEqualTo("MATCHED");
        assertThat(first.get("comparison").textValue()).isEqualTo("MATCH");
        assertThat(first.get("detailsOmitted").booleanValue()).isFalse();
        assertThat(first.get("cobolOutput").textValue()).isEqualTo("X 1\n");
        assertThat(first.get("truncated").booleanValue()).isFalse();
        assertThat(first.get("cobolMillis").longValue()).isEqualTo(12);

        JsonNode second = runs.get(1);
        assertThat(second.get("outcome").textValue()).isEqualTo("TIMEOUT");
        assertThat(second.get("comparison").textValue()).isEqualTo("MISMATCH");
        assertThat(second.get("javaKind").textValue()).isEqualTo("TIMEOUT");
        assertThat(second.get("cobolOutput").textValue()).isEqualTo("A\n");
        assertThat(second.get("javaOutput").textValue()).isEmpty();
        assertThat(second.get("truncated").booleanValue()).isTrue();
        assertThat(second.get("firstDifferenceLine").intValue()).isEqualTo(1);
        assertThat(second.get("javaMillis").longValue()).isEqualTo(5000);

        JsonNode third = runs.get(2);
        List<String> omittedFields = new ArrayList<>();
        third.fieldNames().forEachRemaining(omittedFields::add);
        assertThat(omittedFields).containsExactly("index", "inputLines", "outcome", "comparison", "detailsOmitted");
        assertThat(third.get("detailsOmitted").booleanValue()).isTrue();
    }

    @Test
    void omittedRunsUsesTheDefaultAndAGivenSeedReachesTheVerifier() throws Exception {
        when(verifier.verify(anyString(), any())).thenReturn(report(Verdict.PASSED, "ok"));
        verifyCall(request("SRC", ""));
        ArgumentCaptor<VerifyOptions> options = ArgumentCaptor.forClass(VerifyOptions.class);
        verify(verifier).verify(org.mockito.ArgumentMatchers.eq("SRC"), options.capture());
        assertThat(options.getValue().runs()).isEqualTo(VerifyOptions.DEFAULT_RUNS);
        assertThat(options.getValue().seed()).isEmpty();
        // The server keeps the 5 s per-run limit; compiles get SEANCE_COMPILE_TIMEOUT (default 30 s).
        assertThat(options.getValue().perRunTimeout()).isEqualTo(java.time.Duration.ofSeconds(5));
        assertThat(options.getValue().compileTimeout()).isEqualTo(java.time.Duration.ofSeconds(30));

        org.mockito.Mockito.clearInvocations(verifier);
        verifyCall(request("SRC", "\"runs\":7,\"seed\":\"-9223372036854775808\""));
        verify(verifier).verify(org.mockito.ArgumentMatchers.eq("SRC"), options.capture());
        assertThat(options.getValue().runs()).isEqualTo(7);
        assertThat(options.getValue().seed()).hasValue(Long.MIN_VALUE);
    }

    @Test
    void minimumSeedRoundTripsAsAString() throws Exception {
        VerificationReport base = report(Verdict.PASSED, "ok");
        VerificationReport min = new VerificationReport(base.verdict(), base.message(), 50, 50, 50, 0, 0,
                Long.MIN_VALUE, base.cobcVersion(), base.timings(), List.of(), Optional.empty(), Optional.empty());
        when(verifier.verify(anyString(), any())).thenReturn(min);
        JsonNode json = body(verifyCall(request("X", "\"seed\":\"-9223372036854775808\"")));
        assertThat(json.get("seed").textValue()).isEqualTo("-9223372036854775808");
    }

    @Test
    void badRunsAndSeedGive400NamingTheField() throws Exception {
        for (String extra : List.of("\"runs\":0", "\"runs\":201", "\"runs\":1.5", "\"runs\":\"10\"")) {
            MvcResult result = verifyCall(request("X", extra));
            assertThat(result.getResponse().getStatus()).as(extra).isEqualTo(400);
            assertThat(assertErrorBody(result).get("error").textValue()).contains("\"runs\"", "1 to 200");
        }
        for (String extra : List.of("\"seed\":5", "\"seed\":\"+5\"", "\"seed\":\"9223372036854775808\"")) {
            MvcResult result = verifyCall(request("X", extra));
            assertThat(result.getResponse().getStatus()).as(extra).isEqualTo(400);
            assertThat(assertErrorBody(result).get("error").textValue())
                    .contains("\"seed\"", "-9223372036854775808", "9223372036854775807");
        }
        verifyNoInteractions(verifier);
    }

    @Test
    void oversizedSourceGives413WithoutCallingTheVerifier() throws Exception {
        MvcResult result = verifyCall(request("A".repeat(51_201), ""));
        assertThat(result.getResponse().getStatus()).isEqualTo(413);
        assertErrorBody(result);
        verifyNoInteractions(verifier);
    }

    @Test
    void seanceExceptionGives422() throws Exception {
        when(verifier.verify(anyString(), any()))
                .thenThrow(new UnsupportedFeatureException("EVALUATE is not supported", 12, 12));
        MvcResult result = verifyCall(request(sample("payroll"), ""));
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        JsonNode error = assertErrorBody(result);
        assertThat(error.get("error").textValue()).isEqualTo("EVALUATE is not supported");
        assertThat(error.get("line").intValue()).isEqualTo(12);
        assertThat(error.get("column").intValue()).isEqualTo(12);
    }

    @Test
    void busyGives429WithRetryAfter() throws Exception {
        when(verifier.verify(anyString(), any())).thenReturn(report(Verdict.BUSY, "busy"));
        MvcResult result = verifyCall(request("X", ""));
        assertThat(result.getResponse().getStatus()).isEqualTo(429);
        assertThat(result.getResponse().getHeader("Retry-After")).isEqualTo("5");
        assertThat(assertErrorBody(result).get("error").textValue()).isEqualTo(
                "S\u00e9ance is busy verifying other programs. Please try again in a few seconds.");
    }
}
