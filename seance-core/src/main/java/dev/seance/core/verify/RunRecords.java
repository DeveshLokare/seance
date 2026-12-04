package dev.seance.core.verify;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Collects the {@link RunRecord}s of one verification under size limits: each output is cut to 100 lines and
 * 4 KB, a MATCHED run stores its output once, and once the list holds about 1 MB the remaining runs keep only
 * index, input and outcome.
 */
final class RunRecords {

    static final int MAX_OUTPUT_LINES = 100;
    static final int MAX_OUTPUT_CHARS = 4 * 1024;
    /** About 1 MB of characters (outputs are ISO-8859-1, one character per byte). */
    static final int MAX_TOTAL_CHARS = 1024 * 1024;
    /** Estimated size of the fixed fields of one record (index, outcome, kinds, flags, timings). */
    static final int RECORD_OVERHEAD = 160;
    /** Estimated size of the fixed fields of a record without details. */
    static final int SUMMARY_OVERHEAD = 64;

    private final List<RunRecord> records = new ArrayList<>();
    private long size;
    private boolean full;

    /** Adds the run with 0-based {@code index}. */
    void add(int index, TestInput input, RunOutcome cobol, RunOutcome java, RunComparison comparison,
             long cobolMillis, long javaMillis) {
        RunRecord.Outcome outcome = RunRecord.outcomeOf(comparison.kind(), cobol.kind(), java.kind());
        long inputSize = SUMMARY_OVERHEAD;
        for (String line : input.lines()) {
            inputSize += line.length() + 4;
        }
        Optional<RunRecord.Details> details = Optional.empty();
        if (!full) {
            Cut cobolOut = cut(RunComparator.normalize(cobol.stdout()));
            Optional<Cut> javaOut = outcome == RunRecord.Outcome.MATCHED
                    ? Optional.empty()
                    : Optional.of(cut(RunComparator.normalize(java.stdout())));
            long detailSize = RECORD_OVERHEAD - SUMMARY_OVERHEAD + cobolOut.text().length()
                    + javaOut.map(c -> c.text().length()).orElse(0);
            if (size + inputSize + detailSize <= MAX_TOTAL_CHARS) {
                details = Optional.of(new RunRecord.Details(cobol.kind(), java.kind(), cobolOut.text(),
                        javaOut.map(Cut::text), cobolOut.truncated() || javaOut.map(Cut::truncated).orElse(false),
                        comparison.firstDifferenceLine(), cobolMillis, javaMillis));
                size += detailSize;
            } else {
                full = true;
            }
        }
        size += inputSize;
        records.add(new RunRecord(index + 1, input.lines(), outcome, comparison.kind(), details));
    }

    List<RunRecord> list() {
        return List.copyOf(records);
    }

    record Cut(String text, boolean truncated) {
    }

    /** The first {@link #MAX_OUTPUT_LINES} lines (each with its {@code \n}), then at most {@link #MAX_OUTPUT_CHARS}. */
    static Cut cut(String output) {
        int end = output.length();
        int lines = 0;
        for (int i = 0; i < output.length(); i++) {
            if (output.charAt(i) == '\n' && ++lines == MAX_OUTPUT_LINES) {
                end = i + 1;
                break;
            }
        }
        end = Math.min(end, MAX_OUTPUT_CHARS);
        return end == output.length() ? new Cut(output, false) : new Cut(output.substring(0, end), true);
    }
}
