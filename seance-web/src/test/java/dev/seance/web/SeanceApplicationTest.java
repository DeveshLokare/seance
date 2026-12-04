package dev.seance.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.seance.core.verify.Verifier;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

class SeanceApplicationTest {

    @Test
    void missingTempDirectoryIsCreated(@TempDir Path base) throws Exception {
        Path work = base.resolve("a").resolve("seance");
        SeanceApplication.ensureDirectory(work);
        assertThat(work).isDirectory();
        SeanceApplication.ensureDirectory(work); // existing directory: no error
        assertThat(Files.isDirectory(work)).isTrue();
    }

    @Test
    void contextStartsWithBlankRuntimeJarAndCapsTomcatThreads() {
        try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(SeanceApplication.class)
                .web(WebApplicationType.NONE)
                .run("--seance.runtime-jar=", "--seance.llm.api-key=")) {
            assertThat(ctx.getBean(Verifier.class)).isNotNull();
            assertThat(ctx.getEnvironment().getProperty("server.tomcat.threads.max")).isEqualTo("32");
        }
    }

    @Test
    void badRateLimitFailsStartUpNamingTheVariable() {
        assertThatThrownBy(() -> new SpringApplicationBuilder(SeanceApplication.class)
                .web(WebApplicationType.NONE)
                .run("--seance.rate-limit-per-minute=0").close())
                .hasStackTraceContaining("SEANCE_RATE_LIMIT_PER_MINUTE");
    }
}
