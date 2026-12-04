package dev.seance.web.guard;

import dev.seance.core.verify.CobcRunner;
import dev.seance.core.verify.Verifier;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Puts the Cobc_Stand_In behind the API. Its lookup path comes from {@code --seance.test.cobc-lookup-path};
 * the runtime from {@code --seance.runtime-jar}.
 */
@TestConfiguration(proxyBeanMethods = false)
public class StandInCobcConfig {

    @Bean
    @Primary
    CobcRunner standInCobcRunner(@Value("${seance.test.cobc-lookup-path}") String lookupPath) {
        return new CobcRunner(lookupPath);
    }

    @Bean
    @Primary
    Verifier standInVerifier(@Value("${seance.runtime-jar}") String runtimeJar, CobcRunner standInCobcRunner) {
        return new Verifier(Path.of(runtimeJar), standInCobcRunner);
    }
}
