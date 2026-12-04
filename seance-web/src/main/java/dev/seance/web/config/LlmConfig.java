package dev.seance.web.config;

import dev.seance.core.explain.ExplanationService;
import dev.seance.core.explain.NoOpExplanationService;
import dev.seance.web.llm.DailyCap;
import dev.seance.web.llm.ExplanationParser;
import dev.seance.web.llm.ModelList;
import dev.seance.web.llm.OpenRouterClient;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The model wiring. The Model_List is validated at start-up whether or not a key is set, so a paid model ID
 * fails start-up with a message naming the variable.
 */
@Configuration(proxyBeanMethods = false)
public class LlmConfig {

    private static final Logger LOG = LoggerFactory.getLogger(LlmConfig.class);

    @Bean
    ModelList modelList(SeanceSettings settings) {
        ModelList models = ModelList.parse(settings.llm().model(), settings.llm().fallbackModels());
        LOG.info("explanation models: {}", models.ids());
        return models;
    }

    @Bean
    DailyCap dailyCap(SeanceSettings settings) {
        return new DailyCap(settings.llm().cap(), Clock.systemUTC());
    }

    @Bean
    ExplanationParser explanationParser() {
        return new ExplanationParser();
    }

    @Bean
    ExplanationService explanationService(SeanceSettings settings, ModelList models, DailyCap cap,
                                          ExplanationParser parser) {
        if (!settings.llm().hasKey()) {
            LOG.info("SEANCE_LLM_API_KEY is not set: only stored sample explanations are available");
            return new NoOpExplanationService();
        }
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        LOG.info("explanations through OpenRouter, daily cap {}", cap.cap());
        return new OpenRouterClient(http, OpenRouterClient.ENDPOINT, settings.llm().apiKey(), models, cap, parser);
    }
}
