package dev.seance.web.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.seance.core.CobcAvailability;
import dev.seance.core.Seance;
import dev.seance.core.verify.JavaMutator;
import dev.seance.web.TestApp;
import dev.seance.web.api.ApiTestSupport;
import java.net.http.HttpResponse;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** "Haunt the Java" against real GnuCOBOL: the checker catches a wrong translation. */
@Tag("cobc")
class HauntIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void hauntingASampleIsCaught() throws Exception {
        CobcAvailability.assumeCobc();
        String source = ApiTestSupport.sample("payroll");
        String java = Seance.translate(source).javaSource();
        // A seed whose mutant breaks the gross pay (ADD ... GIVING WS-GROSS), which every input exercises.
        long seed = 0;
        while (true) {
            JavaMutator.Mutant m = HauntService.select(java, seed);
            if (m.operator() == JavaMutator.Operator.ARITHMETIC && m.description().contains("wsGross.store")) {
                break;
            }
            seed++;
            assertThat(seed).as("a seed for the gross-pay mutant").isLessThan(10_000);
        }
        try (TestApp app = TestApp.start()) {
            HttpResponse<String> response = app.post("/api/haunt",
                    JSON.writeValueAsString(Map.of("source", source, "runs", 50, "seed", Long.toString(seed))));
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
            JsonNode body = JSON.readTree(response.body());
            assertThat(body.get("verdict").textValue()).isNotEqualTo("PASSED").isEqualTo("FAILED");
            assertThat(body.get("passed").booleanValue()).isFalse();
            assertThat(body.get("seed").textValue()).isEqualTo(Long.toString(seed));
            JsonNode mutation = body.get("mutation");
            assertThat(mutation.get("operator").textValue()).isEqualTo("ARITHMETIC");
            assertThat(mutation.get("original").textValue()).contains(".add(");
            assertThat(mutation.get("mutated").textValue()).contains(".subtract(");
            assertThat(body.get("failures").size()).isPositive();
        }
    }
}
