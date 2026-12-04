package dev.seance.web.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

class SeanceSettingsTest {

    @ParameterizedTest
    @ValueSource(strings = {"0", "10001", "abc", "-5", "1.5", "99999999999"})
    void badRateLimitsFailNamingTheVariable(String value) {
        assertThatThrownBy(() -> new SeanceSettings("", value))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SEANCE_RATE_LIMIT_PER_MINUTE")
                .hasMessageContaining("1 to 10000");
    }

    @Test
    void unsetRateLimitGivesTen() {
        assertThat(new SeanceSettings(null, null).rateLimit()).isEqualTo(10);
        assertThat(new SeanceSettings("", "  ").rateLimit()).isEqualTo(10);
    }

    @Test
    void boundsAreAccepted() {
        assertThat(new SeanceSettings("", "1").rateLimit()).isEqualTo(1);
        assertThat(new SeanceSettings("", " 10000 ").rateLimit()).isEqualTo(10000);
    }

    @Test
    void compileTimeoutDefaultsToThirtySecondsAndAcceptsItsBounds() {
        assertThat(new SeanceSettings("", "10").compileTimeoutDuration()).isEqualTo(Duration.ofSeconds(30));
        assertThat(new SeanceSettings("", "10", null, " ").compileTimeoutDuration()).isEqualTo(Duration.ofSeconds(30));
        assertThat(new SeanceSettings("", "10", null, "1").compileTimeoutDuration()).isEqualTo(Duration.ofSeconds(1));
        assertThat(new SeanceSettings("", "10", null, " 600 ").compileTimeoutDuration())
                .isEqualTo(Duration.ofSeconds(600));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "601", "30s", "-1", "2.5"})
    void badCompileTimeoutsFailNamingTheVariable(String value) {
        assertThatThrownBy(() -> new SeanceSettings("", "10", null, value))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SEANCE_COMPILE_TIMEOUT")
                .hasMessageContaining("1 to 600");
    }

    @Test
    void runtimeJarIsTrimmedAndNeverNull() {
        assertThat(new SeanceSettings(null, "10").runtimeJar()).isEmpty();
        assertThat(new SeanceSettings(" /opt/x.jar ", "10").runtimeJar()).isEqualTo("/opt/x.jar");
    }
}
