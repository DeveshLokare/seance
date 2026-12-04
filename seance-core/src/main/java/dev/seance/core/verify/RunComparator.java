package dev.seance.core.verify;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.OptionalInt;

/** Compares the COBOL and the Java outcome of one Test_Input. GnuCOBOL's output is the expected one. */
final class RunComparator {

    private RunComparator() {
    }

    /** Every {@code \r\n} pair becomes {@code \n}; every other byte is kept. */
    static byte[] normalize(byte[] stdout) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(stdout.length);
        for (int i = 0; i < stdout.length; i++) {
            if (stdout[i] == '\r' && i + 1 < stdout.length && stdout[i + 1] == '\n') {
                continue;
            }
            out.write(stdout[i]);
        }
        return out.toByteArray();
    }

    /** {@link #normalize(byte[])} on ISO-8859-1 text (one char per byte). */
    static String normalize(String stdout) {
        return new String(normalize(stdout.getBytes(StandardCharsets.ISO_8859_1)), StandardCharsets.ISO_8859_1);
    }

    static RunComparison compare(RunOutcome cobol, RunOutcome java) {
        String expected = normalize(cobol.stdout());
        String actual = normalize(java.stdout());
        boolean equal = expected.equals(actual);
        OptionalInt line = equal ? OptionalInt.empty() : OptionalInt.of(firstDifferenceLine(expected, actual));
        ComparisonKind kind;
        if (cobol.kind() != java.kind()) {
            kind = ComparisonKind.MISMATCH;
        } else {
            kind = switch (cobol.kind()) {
                case TIMEOUT -> ComparisonKind.INCONCLUSIVE;
                case OUTPUT_LIMIT -> equal ? ComparisonKind.INCONCLUSIVE : ComparisonKind.MISMATCH;
                case COMPLETED, CRASHED -> equal ? ComparisonKind.MATCH : ComparisonKind.MISMATCH;
            };
        }
        return new RunComparison(kind, line);
    }

    /** 1-based number of the first line that differs; a missing line counts as different. */
    static int firstDifferenceLine(String expected, String actual) {
        String[] a = expected.split("\n", -1);
        String[] b = actual.split("\n", -1);
        int common = Math.min(a.length, b.length);
        for (int i = 0; i < common; i++) {
            if (!a[i].equals(b[i])) {
                return i + 1;
            }
        }
        return common + 1;
    }
}