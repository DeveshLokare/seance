package dev.seance.web.llm;

import dev.seance.core.explain.ExplanationService;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * An {@link ExplanationService} that, on each call, builds a real {@link OpenRouterClient} against the
 * Fake_OpenRouter with the Model_List currently in {@link #MODELS}. Production keeps the fixed endpoint.
 */
@TestConfiguration(proxyBeanMethods = false)
public class FakeOpenRouterConfig {

    public static final AtomicReference<URI> ENDPOINT = new AtomicReference<>();
    public static final AtomicReference<ModelList> MODELS = new AtomicReference<>(ModelList.parse(null, null));

    @Bean
    @Primary
    ExplanationService fakeOpenRouterExplanationService() {
        HttpClient http = HttpClient.newHttpClient();
        return request -> new OpenRouterClient(http, ENDPOINT.get(), "test-key", MODELS.get(),
                new DailyCap(1000, Clock.systemUTC()), new ExplanationParser()).explain(request);
    }
}
