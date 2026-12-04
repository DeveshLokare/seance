package dev.seance.core.verify;

import java.util.List;
import java.util.OptionalInt;

/**
 * One MISMATCH run.
 *
 * @param run      1-based run number
 * @param expected the COBOL Normalized_Output
 * @param actual   the Java Normalized_Output
 */
public record FailureDetail(int run, List<String> input, String expected, String actual, OutcomeKind expectedKind,
                            OutcomeKind actualKind, OptionalInt firstDifferenceLine) {

    public FailureDetail {
        input = List.copyOf(input);
    }
}