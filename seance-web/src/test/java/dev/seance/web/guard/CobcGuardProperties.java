package dev.seance.web.guard;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.seance.core.Seance;
import dev.seance.core.SeanceException;
import dev.seance.core.TieredTries;
import dev.seance.core.gen.ProgramArbitraries;
import dev.seance.core.gen.TextArbitraries;
import dev.seance.core.print.CobolPrinter;
import dev.seance.web.TestApp;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.statistics.Statistics;
import net.jqwik.api.lifecycle.AddLifecycleHook;
import net.jqwik.api.lifecycle.AfterContainer;
import net.jqwik.api.lifecycle.BeforeContainer;

/** Property 2 of the web-app spec, over real HTTP against one Test_App with the Cobc_Stand_In. */
@AddLifecycleHook(SkipOnWindowsHook.class)
class CobcGuardProperties {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static CobcStandIn standIn;
    private static TestApp app;

    static final List<String> UNSUPPORTED = List.of(
            "CALL \"SYSTEM\" USING WS-CMD",
            "CALL 'PROG'",
            "EVALUATE TRUE WHEN OTHER CONTINUE END-EVALUATE",
            "GO TO P1",
            "STRING A DELIMITED BY SIZE INTO B",
            "OPEN INPUT F1",
            "READ F1",
            "WRITE R1");

    @BeforeContainer
    static void start() {
        if (SkipOnWindowsHook.windows()) {
            return;
        }
        standIn = CobcStandIn.create();
        app = TestApp.start(List.of(StandInCobcConfig.class),
                "--seance.test.cobc-lookup-path=" + standIn.lookupPath());
    }

    @AfterContainer
    static void stop() {
        if (app != null) {
            app.close();
        }
        if (standIn != null) {
            standIn.close();
        }
    }

    static String printed(long seed) {
        return new CobolPrinter().print(ProgramArbitraries.program(seed));
    }

    /** A statement spliced in right after {@code PROCEDURE DIVISION.} (statements before a paragraph are allowed). */
    static String withUnsupported(String source, String statement) {
        int at = source.indexOf("PROCEDURE DIVISION.");
        int lineEnd = source.indexOf('\n', at);
        return source.substring(0, lineEnd + 1) + "           " + statement + "\n" + source.substring(lineEnd + 1);
    }

    @Provide
    Arbitrary<String> sources() {
        Arbitrary<String> accepted = Arbitraries.longs().map(CobcGuardProperties::printed);
        Arbitrary<String> spliced = net.jqwik.api.Combinators.combine(Arbitraries.longs(), Arbitraries.of(UNSUPPORTED))
                .as((seed, statement) -> withUnsupported(printed(seed), statement));
        return Arbitraries.oneOf(accepted, spliced, TextArbitraries.arbitraryText());
    }

    // Feature: web-app, Property 2: GnuCOBOL only ever sees validated programs
    @Property
    @TieredTries(20)
    void onlyValidatedProgramsReachCobc(@ForAll("sources") String source) throws Exception {
        boolean accepted;
        try {
            Seance.translate(source);
            accepted = true;
        } catch (SeanceException e) {
            accepted = false;
        }
        boolean oversized = source.getBytes(StandardCharsets.UTF_8).length > 51_200;
        Statistics.collect(oversized ? "oversized" : accepted ? "accepted" : "rejected");
        Statistics.coverage(coverage -> {
            coverage.check("accepted").count(n -> n > 0);
            coverage.check("rejected").count(n -> n > 0);
        });

        int before = standIn.calls();
        HttpResponse<String> response = app.post("/api/verify",
                JSON.writeValueAsString(Map.of("source", source, "runs", 3)));
        if (oversized) {
            assertThat(response.statusCode()).isEqualTo(413);
            assertThat(standIn.calls()).isEqualTo(before);
        } else if (!accepted) {
            assertThat(response.statusCode()).isEqualTo(422);
            assertThat(standIn.calls()).isEqualTo(before);
        } else {
            if (response.statusCode() == 429) {
                return; // BUSY: no claim about cobc
            }
            assertThat(response.statusCode()).isEqualTo(200);
            JsonNode body = JSON.readTree(response.body());
            assertThat(body.get("verdict").textValue()).isNotEqualTo("BUSY");
            assertThat(standIn.calls()).isGreaterThan(before);
        }
    }
}
