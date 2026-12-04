package dev.seance.web.api;

import java.util.List;

/**
 * The body of {@code POST /api/verify}: a superset of the {@code structure.md} shape ({@code passed},
 * {@code runs}, {@code failures}). {@code seed} is a decimal string because JavaScript numbers lose
 * precision above 2^53.
 */
public record VerifyResponse(boolean passed, String verdict, String message, int runsRequested, int runs,
                             int runsMatched, int runsMismatched, int runsInconclusive, String seed,
                             String cobcVersion, Timings timings, List<Failure> failures, Shrunk shrunk,
                             String diagnostics) {

    /** One MISMATCH run. {@code firstDifferenceLine} is null when the outputs differ only in kind. */
    public record Failure(int run, List<String> input, String expected, String actual, String expectedKind,
                          String actualKind, Integer firstDifferenceLine) {
    }

    /** The first MISMATCH after shrinking, with the Shrinker's budget figures. */
    public record Shrunk(int run, List<String> input, String expected, String actual, String expectedKind,
                         String actualKind, Integer firstDifferenceLine, int candidatesTried,
                         int candidatesAccepted, boolean budgetExhausted) {
    }

    /** Wall-clock milliseconds. */
    public record Timings(long cobcCompileMillis, long javaCompileMillis, long cobolRunsMillis, long javaRunsMillis,
                          long shrinkMillis, long totalMillis) {
    }
}
