package dev.seance.core.verify;

/**
 * Wall-clock milliseconds. The per-side run times are sums of single runs; the two sides overlap, so they can
 * add up to more than {@code totalMillis}.
 */
public record Timings(long cobcCompileMillis, long javaCompileMillis, long cobolRunsMillis, long javaRunsMillis,
                      long shrinkMillis, long totalMillis) {

    public static final Timings ZERO = new Timings(0, 0, 0, 0, 0, 0);
}