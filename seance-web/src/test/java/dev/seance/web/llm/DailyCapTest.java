package dev.seance.web.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class DailyCapTest {

    /** A clock the test can move. */
    static final class MovableClock extends Clock {
        Instant now;

        MovableClock(String instant) {
            now = Instant.parse(instant);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @Test
    void countsUpToTheCap() {
        DailyCap cap = new DailyCap(3, new MovableClock("2026-12-04T10:00:00Z"));
        assertThat(cap.tryAcquire()).isTrue();
        assertThat(cap.tryAcquire()).isTrue();
        assertThat(cap.tryAcquire()).isTrue();
        assertThat(cap.tryAcquire()).isFalse();
        assertThat(cap.used()).isEqualTo(3);
    }

    @Test
    void zeroDisablesModelCalls() {
        DailyCap cap = new DailyCap(0, Clock.systemUTC());
        assertThat(cap.tryAcquire()).isFalse();
        assertThat(cap.used()).isZero();
    }

    @Test
    void resetsAtMidnightUtc() {
        MovableClock clock = new MovableClock("2026-12-04T23:59:59Z");
        DailyCap cap = new DailyCap(1, clock);
        assertThat(cap.tryAcquire()).isTrue();
        assertThat(cap.tryAcquire()).isFalse();
        clock.now = Instant.parse("2026-12-05T00:00:00Z");
        assertThat(cap.used()).isZero();
        assertThat(cap.tryAcquire()).isTrue();
        assertThat(cap.tryAcquire()).isFalse();
    }

    @Test
    void localTimeZoneDoesNotMatter() {
        // 23:30 in UTC-5 is already the next UTC day.
        MovableClock clock = new MovableClock("2026-12-04T23:00:00Z");
        DailyCap cap = new DailyCap(1, clock);
        assertThat(cap.tryAcquire()).isTrue();
        clock.now = Instant.parse("2026-12-04T23:30:00-05:00");
        assertThat(cap.tryAcquire()).isTrue();
    }
}
