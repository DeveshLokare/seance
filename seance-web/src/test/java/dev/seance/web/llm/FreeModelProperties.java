package dev.seance.web.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.seance.core.TieredTries;
import dev.seance.web.TestApp;
import dev.seance.web.api.ApiTestSupport;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.lifecycle.AfterContainer;
import net.jqwik.api.lifecycle.BeforeContainer;

/** Property 4 of the web-app spec, over real HTTP against one Test_App and the Fake_OpenRouter. */
class FreeModelProperties {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final AtomicLong COUNTER = new AtomicLong();
    private static FakeOpenRouter fake;
    private static TestApp app;

    @BeforeContainer
    static void start() {
        fake = new FakeOpenRouter();
        FakeOpenRouterConfig.ENDPOINT.set(fake.uri());
        app = TestApp.start(List.of(FakeOpenRouterConfig.class));
    }

    @AfterContainer
    static void stop() {
        if (app != null) {
            app.close();
        }
        if (fake != null) {
            fake.close();
        }
    }

    static final List<String> FREE = List.of("a/b:free", "meta-llama/llama-3.3-70b-instruct:free",
            "x.y_z~1/w-2:free", "google/gemma-4-31b-it:free", "nvidia/nemotron-3-ultra-550b-a55b:free");
    static final List<String> PAID = List.of("openai/gpt-4o", "anthropic/claude-3-opus", "a/b:FREE",
            "a/b:free:beta", "free", ":free", "a/b:freee");
    static final List<String> NOISY = List.of("", "  ", " a/b:free\t", "a /b:free", "a/b:free\u0000",
            "x/\u0007y:free", "c/d:free\u2028");

    static Arbitrary<String> id() {
        return Arbitraries.frequencyOf(
                net.jqwik.api.Tuple.of(6, Arbitraries.of(FREE)),
                net.jqwik.api.Tuple.of(2, Arbitraries.of(PAID)),
                net.jqwik.api.Tuple.of(2, Arbitraries.of(NOISY)));
    }

    @Provide
    Arbitrary<List<String>> settings() {
        Arbitrary<String> separator = Arbitraries.of(",", " , ", ",,", ", ");
        Arbitrary<String> fallbacks = Combinators.combine(id().list().ofMaxSize(4), separator)
                .as((ids, sep) -> String.join(sep, ids));
        Arbitrary<String> maybeUnset = Arbitraries.frequencyOf(
                net.jqwik.api.Tuple.of(9, fallbacks),
                net.jqwik.api.Tuple.of(1, Arbitraries.just((String) null)));
        return Combinators.combine(id(), maybeUnset).as((m, f) -> {
            List<String> pair = new ArrayList<>();
            pair.add(m);
            pair.add(f);
            return pair;
        });
    }

    /** A program no cache or Sample_Explanation covers. */
    static String freshProgram() {
        return ApiTestSupport.sample("payroll")
                .replace("'EMPLOYEE NAME: '", "'EMPLOYEE NAME " + COUNTER.incrementAndGet() + ": '");
    }

    // Feature: web-app, Property 4: Only free models are ever requested
    @Property
    @TieredTries(20)
    void onlyFreeModelsAreEverRequested(@ForAll("settings") List<String> setting) throws Exception {
        String model = setting.get(0);
        String fallbacks = setting.get(1);
        Throwable failure = catchThrowable(() -> ModelList.parse(model, fallbacks));
        if (failure != null) {
            assertThat(failure).isInstanceOf(IllegalStateException.class);
            boolean modelBad = model != null && !model.isBlank() && !ModelList.isFree(model.strip());
            assertThat(failure.getMessage()).startsWith(modelBad ? "SEANCE_LLM_MODEL: " : "SEANCE_LLM_FALLBACK_MODELS: ")
                    .contains("is not a free model");
            return;
        }
        ModelList models = ModelList.parse(model, fallbacks);
        assertThat(models.ids()).allSatisfy(id -> assertThat(id).endsWith(":free"));
        FakeOpenRouterConfig.MODELS.set(models);
        int before = fake.requests().size();
        HttpResponse<String> response = app.post("/api/explain",
                JSON.writeValueAsString(Map.of("source", freshProgram())));
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(response.body()).get("origin").textValue()).isEqualTo("model");
        List<FakeOpenRouter.Recorded> requests = fake.requests();
        assertThat(requests).hasSize(before + 1);
        JsonNode sent = requests.get(requests.size() - 1).body();
        assertThat(sent.has("model")).isFalse();
        List<String> sentModels = new ArrayList<>();
        sent.get("models").forEach(n -> sentModels.add(n.textValue()));
        assertThat(sentModels).isEqualTo(models.ids()).allSatisfy(id -> assertThat(id).endsWith(":free"));
    }
}
