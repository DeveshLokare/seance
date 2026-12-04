package dev.seance.core.verify;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * One executed run of a verification, in run order, so a user can inspect every test case and not only the
 * failures. Built by {@link RunRecords}; the summary counts of the {@link VerificationReport} are derived from
 * the same comparisons.
 *
 * @param index      1-based run number
 * @param inputLines the stdin lines of the run
 * @param outcome    what the user sees: MATCHED, MISMATCHED, TIMEOUT, CRASHED or INCONCLUSIVE
 * @param comparison the {@link ComparisonKind} that the report's counts are made of; a TIMEOUT outcome can be a
 *                   MISMATCH (one side timed out) or INCONCLUSIVE (both did)
 * @param details    outputs and timings; empty when the run list had reached its size cap
 *                   ({@link RunRecords#MAX_TOTAL_CHARS}) before this run
 */
public record RunRecord(int index, List<String> inputLines, Outcome outcome, ComparisonKind comparison,
                        Optional<Details> details) {

    public enum Outcome {
        MATCHED,
        MISMATCHED,
        TIMEOUT,
        CRASHED,
        INCONCLUSIVE
    }

    /**
     * @param cobolOutput         the COBOL Normalized_Output, cut to {@link RunRecords#MAX_OUTPUT_LINES} lines
     *                            and {@link RunRecords#MAX_OUTPUT_CHARS} characters
     * @param javaOutput          the Java Normalized_Output, cut the same way; empty for a MATCHED run, whose
     *                            two outputs are identical
     * @param truncated           whether either output was cut
     * @param firstDifferenceLine computed on the full outputs; empty when they are equal
     * @param cobolMillis         wall-clock time of the COBOL run
     * @param javaMillis          wall-clock time of the Java run
     */
    public record Details(OutcomeKind cobolKind, OutcomeKind javaKind, String cobolOutput,
                          Optional<String> javaOutput, boolean truncated, OptionalInt firstDifferenceLine,
                          long cobolMillis, long javaMillis) {

        Details withoutTimings() {
            return new Details(cobolKind, javaKind, cobolOutput, javaOutput, truncated, firstDifferenceLine, 0, 0);
        }
    }

    public RunRecord {
        inputLines = List.copyOf(inputLines);
    }

    /** True when the run list reached its size cap and this run keeps only index, input and outcome. */
    public boolean detailsOmitted() {
        return details.isEmpty();
    }

    RunRecord withoutTimings() {
        return new RunRecord(index, inputLines, outcome, comparison, details.map(Details::withoutTimings));
    }

    /** The outcome shown for a comparison and the two run kinds. */
    static Outcome outcomeOf(ComparisonKind comparison, OutcomeKind cobol, OutcomeKind java) {
        if (comparison == ComparisonKind.MATCH) {
            return Outcome.MATCHED;
        }
        if (cobol == OutcomeKind.TIMEOUT || java == OutcomeKind.TIMEOUT) {
            return Outcome.TIMEOUT;
        }
        if (comparison == ComparisonKind.INCONCLUSIVE) {
            return Outcome.INCONCLUSIVE;
        }
        if (cobol == OutcomeKind.CRASHED || java == OutcomeKind.CRASHED) {
            return Outcome.CRASHED;
        }
        return Outcome.MISMATCHED;
    }
}
