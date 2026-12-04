package dev.seance.core;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

class TierTest {

    @Test
    void unsetPropertyIsDefaultTier() {
        assertThat(Tier.of(null)).isEqualTo(Tier.DEFAULT);
        assertThat(Tier.DEFAULT.tries(15)).isEqualTo(15);
        assertThat(Tier.DEFAULT.isThorough()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"false,DEFAULT", "TRUE,THOROUGH", "true,THOROUGH", "yes,DEFAULT", "'',DEFAULT", "1,DEFAULT"})
    void valueSelectsTier(String value, Tier expected) {
        assertThat(Tier.of(value)).isEqualTo(expected);
    }

    @Test
    void thoroughTierAlwaysUsesOneHundredTries() {
        assertThat(Tier.THOROUGH.tries(7)).isEqualTo(100);
        assertThat(Tier.THOROUGH.tries(100)).isEqualTo(100);
        assertThat(Tier.THOROUGH.isThorough()).isTrue();
    }

    @Test
    void currentReadsTheSystemProperty() {
        assertThat(Tier.current()).isEqualTo(Tier.of(System.getProperty(Tier.PROPERTY)));
    }
}
