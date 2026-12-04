package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class VerifyOptionsTest {

    @Test
    void defaults() {
        VerifyOptions o = VerifyOptions.defaults();
        assertThat(o.runs()).isEqualTo(100);
        assertThat(o.seed()).isEmpty();
        assertThat(o.perRunTimeout()).isEqualTo(Duration.ofSeconds(5));
    }

    @Test
    void runsMustBeBetweenOneAndTwoHundred() {
        assertThat(VerifyOptions.defaults().withRuns(1).runs()).isEqualTo(1);
        assertThat(VerifyOptions.defaults().withRuns(200).runs()).isEqualTo(200);
        assertThatThrownBy(() -> VerifyOptions.defaults().withRuns(0))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("between 1 and 200").hasMessageContaining("0");
        assertThatThrownBy(() -> VerifyOptions.defaults().withRuns(201))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("201");
    }

    @Test
    void timeoutMustBePositiveAndAtMostFiveSeconds() {
        assertThat(VerifyOptions.defaults().withPerRunTimeout(Duration.ofMillis(1)).perRunTimeout())
                .isEqualTo(Duration.ofMillis(1));
        assertThat(VerifyOptions.defaults().withPerRunTimeout(Duration.ofSeconds(5)).perRunTimeout())
                .isEqualTo(Duration.ofSeconds(5));
        assertThatThrownBy(() -> VerifyOptions.defaults().withPerRunTimeout(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> VerifyOptions.defaults().withPerRunTimeout(Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> VerifyOptions.defaults().withPerRunTimeout(Duration.ofMillis(5001)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("at most 5 s");
    }

    @Test
    void withSeedKeepsTheOtherFields() {
        VerifyOptions o = VerifyOptions.defaults().withRuns(7).withSeed(42L);
        assertThat(o.seed()).hasValue(42L);
        assertThat(o.runs()).isEqualTo(7);
    }
}