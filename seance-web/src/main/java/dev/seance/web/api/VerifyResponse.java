package dev.seance.web.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * The body of {@code POST /api/verify} and {@code POST /api/haunt}: a superset of the {@code structure.md} shape
 * ({@code passed}, {@code runs}, {@code failures}). {@code seed} is a decimal string because JavaScript numbers
 * lose precision above 2^53. {@code mutation} is present only for {@code /api/haunt}.
 */
public record VerifyResponse(boolean passed, String verdict, String message, int runsRequested, int runs,
                             int runsMatched, int runsMismatched, int runsInconclusive, String seed,
                             String cobcVersion, Timings timings, List<Failure> failures, Shrunk shrunk,
                             String diagnostics, @JsonInclude(JsonInclude.Include.NON_NULL) Mutation mutation) {

    /** Without a mutation (the {@code /api/verify} shape). */
    public VerifyResponse(boolean passed, String verdict, String message, int runsRequested, int runs,
                          int runsMatched, int runsMismatched, int runsInconclusive, String seed,
                          String cobcVersion, Timings timings, List<Failure> failures, Shrunk shrunk,
                          String diagnostics) {
        this(passed, verdict, message, runsRequested, runs, runsMatched, runsMismatched, runsInconclusive, seed,
                cobcVersion, timings, failures, shrunk, diagnostics, null);
    }

    public VerifyResponse withMutation(Mutation m) {
        return new VerifyResponse(passed, verdict, message, runsRequested, runs, runsMatched, runsMismatched,
                runsInconclusive, seed, cobcVersion, timings, failures, shrunk, diagnostics, m);
    }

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

    /**
     * The single-site change "Haunt the Java" made to the server's translation.
     *
     * @param operator ARITHMETIC, DECIMAL_LITERAL or COMPARISON
     * @param line     1-based Java line
     * @param original that line of the translation
     * @param mutated  the same line of the mutant
     */
    public record Mutation(String operator, int line, String original, String mutated) {
    }
}
