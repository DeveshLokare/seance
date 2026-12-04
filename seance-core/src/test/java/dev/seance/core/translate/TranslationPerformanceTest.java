package dev.seance.core.translate;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.seance.core.Seance;
import dev.seance.core.parser.FrontEndPerformanceTest;

/** Requirement 18: translating a 1,000-line program takes under a second (median of 10 runs after 5 warm-ups). */
class TranslationPerformanceTest {

    @Test
    void aThousandLineProgramTranslatesInUnderOneSecond() {
        String source = FrontEndPerformanceTest.thousandLineProgram();
        assertThat(source.lines().count()).isGreaterThanOrEqualTo(1000);
        for (int k = 0; k < 5; k++) {
            Seance.translate(source);
        }
        List<Long> nanos = new ArrayList<>();
        for (int k = 0; k < 10; k++) {
            long start = System.nanoTime();
            Seance.translate(source);
            nanos.add(System.nanoTime() - start);
        }
        Collections.sort(nanos);
        long median = (nanos.get(4) + nanos.get(5)) / 2;
        assertThat(median).as("median translate time in ms: %d", median / 1_000_000).isLessThan(1_000_000_000L);
    }
}
