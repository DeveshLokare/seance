package dev.seance.core.verify;

import java.util.OptionalInt;

/** The verdict rules and the message texts of a finished comparison. */
final class Verdicts {

    /** Inputs with a timeout on either side after which the checker stops. */
    static final int TIMEOUT_STOP = 3;

    private Verdicts() {
    }

    /** Applied after the preparation table: mismatches first, then anything inconclusive or unexecuted. */
    static Verdict of(int requested, int executed, int mismatched, int inconclusive) {
        if (mismatched >= 1) {
            return Verdict.FAILED;
        }
        if (inconclusive >= 1 || executed < requested) {
            return Verdict.INCONCLUSIVE;
        }
        return Verdict.PASSED;
    }

    static String message(Verdict verdict, int requested, int executed, int mismatched, int inconclusive,
                          boolean stoppedEarly, FailureDetail first) {
        String text = switch (verdict) {
            case PASSED -> "All " + executed + " runs matched GnuCOBOL.";
            case FAILED -> mismatched + " of " + executed + " runs differ from GnuCOBOL. " + firstDifference(first);
            case INCONCLUSIVE -> "No difference found, but " + inconclusive + " of " + executed
                    + " runs were inconclusive.";
            default -> throw new IllegalArgumentException("no run message for " + verdict);
        };
        if (stoppedEarly) {
            text += " Verification stopped after " + TIMEOUT_STOP + " timed-out runs; " + executed + " of "
                    + requested + " runs executed.";
        }
        return text;
    }

    private static String firstDifference(FailureDetail first) {
        if (first == null) {
            return "";
        }
        OptionalInt line = first.firstDifferenceLine();
        if (line.isPresent()) {
            return "First difference: run " + first.run() + ", line " + line.getAsInt() + ".";
        }
        return "First difference: run " + first.run() + ": outcome " + first.expectedKind() + " vs "
                + first.actualKind() + ".";
    }
}