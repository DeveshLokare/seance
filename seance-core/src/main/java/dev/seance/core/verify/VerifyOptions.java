package dev.seance.core.verify;

import java.time.Duration;
import java.util.OptionalLong;

/**
 * What to verify: the number of runs (1 to 200), an optional Seed (random when absent), and the timeout of a
 * single run (more than 0 and at most 5 s, the limit from tech.md).
 */
public record VerifyOptions(int runs, OptionalLong seed, Duration perRunTimeout) {

    public static final int DEFAULT_RUNS = 100;
    public static final int MAX_RUNS = 200;
    public static final Duration MAX_TIMEOUT = Duration.ofSeconds(5);

    public VerifyOptions {
        if (runs < 1 || runs > MAX_RUNS) {
            throw new IllegalArgumentException("runs must be between 1 and " + MAX_RUNS + ", got " + runs);
        }
        if (perRunTimeout.isZero() || perRunTimeout.isNegative() || perRunTimeout.compareTo(MAX_TIMEOUT) > 0) {
            throw new IllegalArgumentException(
                    "perRunTimeout must be more than 0 and at most 5 s, got " + perRunTimeout);
        }
    }

    public static VerifyOptions defaults() {
        return new VerifyOptions(DEFAULT_RUNS, OptionalLong.empty(), MAX_TIMEOUT);
    }

    public VerifyOptions withRuns(int newRuns) {
        return new VerifyOptions(newRuns, seed, perRunTimeout);
    }

    public VerifyOptions withSeed(long newSeed) {
        return new VerifyOptions(runs, OptionalLong.of(newSeed), perRunTimeout);
    }

    public VerifyOptions withPerRunTimeout(Duration timeout) {
        return new VerifyOptions(runs, seed, timeout);
    }
}