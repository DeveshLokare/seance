package dev.seance.web.config;

import dev.seance.core.verify.CobcRunner;
import dev.seance.core.verify.Verifier;
import java.nio.file.Path;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The core beans: the JVM-wide cobc runner and the Verifier. Tests replace them with {@code @Primary} beans. */
@Configuration(proxyBeanMethods = false)
public class CoreConfig {

    @Bean
    CobcRunner cobcRunner() {
        return Verifier.defaultCobc();
    }

    /** A blank runtime jar gives a Verifier that reports UNAVAILABLE. */
    @Bean
    Verifier verifier(SeanceSettings settings, CobcRunner cobcRunner) {
        Path runtime = settings.runtimeJar().isBlank() ? null : Path.of(settings.runtimeJar());
        return new Verifier(runtime, cobcRunner);
    }
}
