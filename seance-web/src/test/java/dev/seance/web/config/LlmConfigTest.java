package dev.seance.web.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.seance.core.explain.ExplanationService;
import dev.seance.core.explain.NoOpExplanationService;
import dev.seance.web.SeanceApplication;
import dev.seance.web.llm.OpenRouterClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

class LlmConfigTest {

    private static ConfigurableApplicationContext start(String... args) {
        return new SpringApplicationBuilder(SeanceApplication.class).web(WebApplicationType.NONE).run(args);
    }

    @Test
    void blankKeyWiresTheNoOpService() {
        try (ConfigurableApplicationContext ctx = start("--seance.llm.api-key=")) {
            assertThat(ctx.getBean(ExplanationService.class)).isInstanceOf(NoOpExplanationService.class);
        }
    }

    @Test
    void aKeyWiresTheOpenRouterClient() {
        try (ConfigurableApplicationContext ctx = start("--seance.llm.api-key=sk-test")) {
            assertThat(ctx.getBean(ExplanationService.class)).isInstanceOf(OpenRouterClient.class);
            assertThat(ctx.getBean(SeanceSettings.class).llm().toString()).doesNotContain("sk-test").contains("***");
        }
    }

    @Test
    void aPaidModelFailsStartUpNamingTheVariableEvenWithoutAKey() {
        assertThatThrownBy(() -> start("--seance.llm.api-key=", "--seance.llm.model=openai/gpt-4o").close())
                .hasStackTraceContaining("SEANCE_LLM_MODEL: model 'openai/gpt-4o' is not a free model");
        assertThatThrownBy(() -> start("--seance.llm.fallback-models=x/y:free,paid/model").close())
                .hasStackTraceContaining("SEANCE_LLM_FALLBACK_MODELS: model 'paid/model'");
    }

    @Test
    void aBadDailyCapFailsStartUpNamingTheVariable() {
        for (String value : new String[] {"-1", "1001", "many"}) {
            assertThatThrownBy(() -> start("--seance.llm.daily-cap=" + value).close())
                    .hasStackTraceContaining("SEANCE_LLM_DAILY_CAP must be an integer from 0 to 1000");
        }
    }
}
