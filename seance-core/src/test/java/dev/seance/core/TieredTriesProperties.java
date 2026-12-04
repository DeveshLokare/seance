package dev.seance.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicInteger;
import net.jqwik.api.Property;
import net.jqwik.api.lifecycle.AfterContainer;

/** Shows that {@link TieredTries} sets the try count in both tiers. */
class TieredTriesProperties {

    private static final AtomicInteger TRIES = new AtomicInteger();

    @Property
    @TieredTries(7)
    void countsItsTries(@net.jqwik.api.ForAll int ignored) {
        TRIES.incrementAndGet();
    }

    @AfterContainer
    static void triesMatchTheTier() {
        assertThat(TRIES.get()).isEqualTo(Tier.current().tries(7));
    }
}
