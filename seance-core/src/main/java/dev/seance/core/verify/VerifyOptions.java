package dev.seance.core.verify;

import java.time.Duration;
import java.util.OptionalLong;

/**
 * What to verify: the number of runs (1 to 200), an optional Seed (random when absent), the timeout of a single
 * run, and the timeout of each compilation (cobc and the in-process Java compiler).
 *
 * <p>The per-run timeout is 5 s by default, the limit from tech.md, and the server always uses that default.
 * Longer values (up to {@link #MAX_PER_RUN_TIMEOUT}) exist for the property tests on slow CI machines. The compile
 * timeout is separate, so a slow compile never counts against the per-run limit.
 */
public record VerifyOptions(int runs, OptionalLong seed, Duration perRunTimeout, Duration compileTimeout) {

    public static final int DEFAULT_RUNS = 100;
    public static final int MAX_RUNS = 200;
    /** The per-run timeout of every verification the server runs (tech.md). */
    public static final Duration DEFAULT_PER_RUN_TIMEOUT = Duration.ofSeconds(5);
    /** Upper bound of an explicitly set per-run timeout; only tests set one. */
    public static final Duration MAX_PER_RUN_TIMEOUT = Duration.ofSeconds(60);
    /** The default of {@code SEANCE_COMPILE_TIMEOUT}. */
    public static final Duration DEFAULT_COMPILE_TIMEOUT = Duration.ofSeconds(30);
    public static final Duration MAX_COMPILE_TIMEOUT = Duration.ofMinutes(10);

    public VerifyOptions {
        if (runs < 1 || runs > MAX_RUNS) {
            throw new IllegalArgumentException("runs must be between 1 and " + MAX_RUNS + ", got " + runs);
        }
        if (!within(perRunTimeout, MAX_PER_RUN_TIMEOUT)) {
            throw new IllegalArgumentException(
                    "perRunTimeout must be more than 0 and at most 60 s, got " + perRunTimeout);
        }
        if (!within(compileTimeout, MAX_COMPILE_TIMEOUT)) {
            throw new IllegalArgumentException(
                    "compileTimeout must be more than 0 and at most 10 min, got " + compileTimeout);
        }
    }

    private static boolean within(Duration d, Duration max) {
        return d != null && !d.isZero() && !d.isNegative() && d.compareTo(max) <= 0;
    }

    public static VerifyOptions defaults() {
        return new VerifyOptions(DEFAULT_RUNS, OptionalLong.empty(), DEFAULT_PER_RUN_TIMEOUT,
                DEFAULT_COMPILE_TIMEOUT);
    }

    public VerifyOptions withRuns(int newRuns) {
        return new VerifyOptions(newRuns, seed, perRunTimeout, compileTimeout);
    }

    public VerifyOptions withSeed(long newSeed) {
        return new VerifyOptions(runs, OptionalLong.of(newSeed), perRunTimeout, compileTimeout);
    }

    public VerifyOptions withPerRunTimeout(Duration timeout) {
        return new VerifyOptions(runs, seed, timeout, compileTimeout);
    }

    public VerifyOptions withCompileTimeout(Duration timeout) {
        return new VerifyOptions(runs, seed, perRunTimeout, timeout);
    }
}
