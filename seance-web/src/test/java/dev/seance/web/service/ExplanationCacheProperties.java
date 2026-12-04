package dev.seance.web.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.seance.core.TieredTries;
import dev.seance.web.TestApp;
import dev.seance.web.api.ApiTestSupport;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;
import net.jqwik.api.lifecycle.AfterContainer;
import net.jqwik.api.lifecycle.BeforeContainer;

/** Property 5 of the web-app spec, over real HTTP against one Test_App with a fake Explanation_Service. */
class ExplanationCacheProperties {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final AtomicLong COUNTER = new AtomicLong();
    private static TestApp app;

    @BeforeContainer
    static void start() {
        app = TestApp.start(List.of(FakeExplanationConfig.class));
    }

    @AfterContainer
    static void stop() {
        if (app != null) {
            app.close();
        }
    }

    static String template(long n) {
        return ApiTestSupport.sample("savings-goal")
                .replace("'SAVINGS GOAL: '", "'SAVINGS GOAL " + n + ": '");
    }

    // Feature: web-app, Property 5: The cache returns each source its own explanation
    @Property
    @TieredTries(20)
    void eachSourceGetsItsOwnFirstSuccessfulExplanation(@ForAll @IntRange(min = 1, max = 8) int poolSize,
            @ForAll @Size(min = 1, max = 30) List<@IntRange(min = 0, max = 7) Integer> sequence) throws Exception {
        List<String> pool = new ArrayList<>();
        for (int i = 0; i < poolSize; i++) {
            String source = template(COUNTER.incrementAndGet());
            pool.add(source);
            FakeExplanationConfig.FAIL_FIRST.put(source, i % 2 == 1);
        }
        Map<String, String> firstSuccess = new HashMap<>();
        Map<String, Integer> calls = new HashMap<>();
        for (int raw : sequence) {
            String source = pool.get(raw % poolSize);
            String hash = Hashes.sha256(source);
            HttpResponse<String> response = app.post("/api/explain", JSON.writeValueAsString(Map.of("source", source)));
            assertThat(response.statusCode()).isEqualTo(200);
            JsonNode body = JSON.readTree(response.body());
            String origin = body.get("origin").textValue();
            String summary = body.get("summary").textValue();
            if (firstSuccess.containsKey(source)) {
                assertThat(origin).isEqualTo("cache");
                assertThat(summary).isEqualTo(firstSuccess.get(source));
                continue;
            }
            int call = calls.merge(source, 1, Integer::sum);
            boolean failsNow = call == 1 && pool.indexOf(source) % 2 == 1;
            if (failsNow) {
                assertThat(body.get("status").textValue()).isEqualTo("UNAVAILABLE");
                assertThat(origin).isEqualTo("none");
            } else {
                assertThat(origin).isEqualTo("model");
                assertThat(summary).startsWith(hash + "#");
                firstSuccess.put(source, summary);
            }
        }
        // Never another source's explanation.
        firstSuccess.forEach((source, summary) -> assertThat(summary).startsWith(Hashes.sha256(source) + "#"));
    }
}
