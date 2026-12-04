package dev.seance.web.guard;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.seance.web.TestApp;
import dev.seance.web.api.ApiTestSupport;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Requirement 4: only validated programs reach GnuCOBOL. Untagged (needs a POSIX shell, not cobc), so it runs
 * in the Default_Tier on Linux and skips itself on Windows.
 */
class CobcGuardTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static CobcStandIn standIn;
    private static TestApp app;

    @BeforeAll
    static void start() {
        standIn = CobcStandIn.create();
        app = TestApp.start(List.of(StandInCobcConfig.class),
                "--seance.test.cobc-lookup-path=" + standIn.lookupPath());
    }

    @AfterAll
    static void stop() {
        if (app != null) {
            app.close();
        }
        if (standIn != null) {
            standIn.close();
        }
    }

    static int lineOf(String source, String statement) {
        List<String> lines = source.lines().toList();
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).contains(statement)) {
                return i + 1;
            }
        }
        throw new AssertionError("statement not found");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "CALL \"SYSTEM\" USING WS-CMD | CALL",
            "CALL 'PROG' | CALL",
            "EVALUATE TRUE WHEN OTHER CONTINUE END-EVALUATE | EVALUATE",
            "GO TO MAIN-PARA | GO",
            "STRING A DELIMITED BY SIZE INTO B | STRING",
            "OPEN INPUT F1 | OPEN"})
    void unsupportedStatementsGive422AndNeverReachCobc(String statement, String construct) throws Exception {
        String source = ApiTestSupport.spliced("payroll", statement);
        int before = standIn.calls();
        HttpResponse<String> response = app.post("/api/verify", JSON.writeValueAsString(Map.of("source", source)));
        assertThat(response.statusCode()).isEqualTo(422);
        JsonNode error = JSON.readTree(response.body());
        assertThat(error.get("error").textValue()).contains(construct);
        assertThat(error.get("line").intValue()).isEqualTo(lineOf(source, statement));
        assertThat(standIn.calls()).isEqualTo(before);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "CALL \"SYSTEM\" USING WS-CMD | CALL",
            "EVALUATE TRUE WHEN OTHER CONTINUE END-EVALUATE | EVALUATE",
            "OPEN INPUT F1 | OPEN"})
    void hauntingUnsupportedStatementsGives422AndNeverReachesCobc(String statement, String construct)
            throws Exception {
        String source = ApiTestSupport.spliced("payroll", statement);
        int before = standIn.calls();
        HttpResponse<String> response = app.post("/api/haunt", JSON.writeValueAsString(Map.of("source", source)));
        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(JSON.readTree(response.body()).get("error").textValue()).contains(construct);
        assertThat(standIn.calls()).isEqualTo(before);
    }

    @Test
    void aHauntRequestCarryingJavaGives400AndNeverReachesCobc() throws Exception {
        int before = standIn.calls();
        HttpResponse<String> response = app.post("/api/haunt", JSON.writeValueAsString(Map.of(
                "source", ApiTestSupport.sample("payroll"), "java", "class Payroll { }")));
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(JSON.readTree(response.body()).get("error").textValue()).contains("\"java\"");
        assertThat(standIn.calls()).isEqualTo(before);
    }

    @Test
    void anAcceptedProgramReachesTheStandIn() throws Exception {
        int before = standIn.calls();
        HttpResponse<String> response = app.post("/api/verify",
                JSON.writeValueAsString(Map.of("source", ApiTestSupport.sample("payroll"), "runs", 5)));
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(response.body()).get("verdict").textValue()).isEqualTo("FAILED");
        assertThat(standIn.calls()).isGreaterThan(before);
        assertThat(standIn.lines()).anyMatch(l -> l.contains("-x -o prog prog.cbl"));
    }
}
