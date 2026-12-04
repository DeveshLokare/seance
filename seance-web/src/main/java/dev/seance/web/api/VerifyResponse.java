package dev.seance.web.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * The body of {@code POST /api/verify} and {@code POST /api/haunt}: a superset of the {@code structure.md} shape
 * ({@code passed}, {@code runs}, {@code failures}). {@code seed} is a decimal string because JavaScript numbers
 * lose precision above 2^53. {@code runRecords} lists every executed run in order. {@code mutation} is present
 * only for {@code /api/haunt}.
 */
public record VerifyResponse(boolean passed, String verdict, String message, int runsRequested, int runs,
                             int runsMatched, int runsMismatched, int runsInconclusive, String seed,
                             String cobcVersion, Timings timings, List<Failure> failures, Shrunk shrunk,
                             String diagnostics, List<RunRecord> runRecords,
                             @JsonInclude(JsonInclude.Include.NON_NULL) Mutation mutation) {

    /** Without a mutation (the {@code /api/verify} shape). */
    public VerifyResponse(boolean passed, String verdict, String message, int runsRequested, int runs,
                          int runsMatched, int runsMismatched, int runsInconclusive, String seed,
                          String cobcVersion, Timings timings, List<Failure> failures, Shrunk shrunk,
                          String diagnostics, List<RunRecord> runRecords) {
        this(passed, verdict, message, runsRequested, runs, runsMatched, runsMismatched, runsInconclusive, seed,
                cobcVersion, timings, failures, shrunk, diagnostics, runRecords, null);
    }

    public VerifyResponse withMutation(Mutation m) {
        return new VerifyResponse(passed, verdict, message, runsRequested, runs, runsMatched, runsMismatched,
                runsInconclusive, seed, cobcVersion, timings, failures, shrunk, diagnostics, runRecords, m);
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

    /**
     * One executed run, in run order. {@code outcome} is MATCHED, MISMATCHED, TIMEOUT, CRASHED or INCONCLUSIVE;
     * {@code comparison} is MATCH, MISMATCH or INCONCLUSIVE, the value the run counts are made of. When
     * {@code detailsOmitted} is true (the run list reached about 1 MB) only {@code index}, {@code inputLines},
     * {@code outcome}, {@code comparison} and {@code detailsOmitted} are present. {@code javaOutput} is absent
     * for a MATCHED run (it equals {@code cobolOutput}); {@code firstDifferenceLine} is absent when the outputs
     * are equal.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RunRecord(int index, List<String> inputLines, String outcome, String comparison,
                            boolean detailsOmitted, String cobolKind, String javaKind, String cobolOutput,
                            String javaOutput, Boolean truncated, Integer firstDifferenceLine, Long cobolMillis,
                            Long javaMillis) {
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
