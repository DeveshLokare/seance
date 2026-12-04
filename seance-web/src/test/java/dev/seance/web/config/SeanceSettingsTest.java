package dev.seance.web.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
    void runtimeJarIsTrimmedAndNeverNull() {
        assertThat(new SeanceSettings(null, "10").runtimeJar()).isEmpty();
        assertThat(new SeanceSettings(" /opt/x.jar ", "10").runtimeJar()).isEqualTo("/opt/x.jar");
    }
}
