package dev.seance.web.guard;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class RateLimiterTest {

    static final class TestClock extends Clock {
        Instant now = Instant.parse("2026-12-04T10:00:00Z");

        void advance(Duration d) {
            now = now.plus(d);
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
    void allowsTheLimitThenRejectsWithRetryAfterRoundedUp() {
        TestClock clock = new TestClock();
        RateLimiter limiter = new RateLimiter(3, 100, clock);
        for (int i = 0; i < 3; i++) {
            assertThat(limiter.tryAcquire("a")).isInstanceOf(RateLimiter.Decision.Allowed.class);
            clock.advance(Duration.ofMillis(10_100));
        }
        // First request at t=0, now t=30.3 s: wait 29.7 s, rounded up to 30.
        assertThat(limiter.tryAcquire("a")).isEqualTo(new RateLimiter.Decision.Rejected(30));
        assertThat(limiter.tryAcquire("b")).isInstanceOf(RateLimiter.Decision.Allowed.class);
    }

    @Test
    void rejectedRequestsAreNotRecorded() {
        TestClock clock = new TestClock();
        RateLimiter limiter = new RateLimiter(1, 100, clock);
        assertThat(limiter.tryAcquire("a")).isInstanceOf(RateLimiter.Decision.Allowed.class);
        for (int i = 0; i < 59; i++) {
            clock.advance(Duration.ofSeconds(1));
            assertThat(limiter.tryAcquire("a")).isInstanceOf(RateLimiter.Decision.Rejected.class);
        }
        clock.advance(Duration.ofSeconds(1));
        assertThat(limiter.tryAcquire("a")).isInstanceOf(RateLimiter.Decision.Allowed.class);
    }

    @Test
    void retryAfterIsAtLeastOneSecond() {
        TestClock clock = new TestClock();
        RateLimiter limiter = new RateLimiter(1, 100, clock);
        limiter.tryAcquire("a");
        clock.advance(Duration.ofMillis(59_999));
        assertThat(limiter.tryAcquire("a")).isEqualTo(new RateLimiter.Decision.Rejected(1));
    }

    @Test
    void entriesExpireAfterSixtySeconds() {
        TestClock clock = new TestClock();
        RateLimiter limiter = new RateLimiter(2, 100, clock);
        limiter.tryAcquire("a");
        limiter.tryAcquire("a");
        assertThat(limiter.tryAcquire("a")).isInstanceOf(RateLimiter.Decision.Rejected.class);
        clock.advance(Duration.ofSeconds(60));
        assertThat(limiter.tryAcquire("a")).isInstanceOf(RateLimiter.Decision.Allowed.class);
    }

    @Test
    void atCapacityExpiredClientsGoFirstThenTheLeastRecentlyUsed() {
        TestClock clock = new TestClock();
        RateLimiter limiter = new RateLimiter(1, 3, clock);
        limiter.tryAcquire("old");
        clock.advance(Duration.ofSeconds(61));
        limiter.tryAcquire("b");
        limiter.tryAcquire("c");
        limiter.tryAcquire("d"); // "old" has expired and is removed; b, c, d remain
        assertThat(limiter.size()).isEqualTo(3);
        // b, c, d are all live: adding e evicts the least recently used (b), whose block is forgotten.
        limiter.tryAcquire("c");
        limiter.tryAcquire("e");
        assertThat(limiter.size()).isEqualTo(3);
        assertThat(limiter.tryAcquire("b")).isInstanceOf(RateLimiter.Decision.Allowed.class); // b was evicted
        assertThat(limiter.tryAcquire("c")).isInstanceOf(RateLimiter.Decision.Rejected.class);
    }

    @Test
    void tenThousandClientsFit() {
        RateLimiter limiter = new RateLimiter(10, 10_000, new TestClock());
        for (int i = 0; i < 10_500; i++) {
            limiter.tryAcquire("client-" + i);
        }
        assertThat(limiter.size()).isEqualTo(10_000);
    }
}
