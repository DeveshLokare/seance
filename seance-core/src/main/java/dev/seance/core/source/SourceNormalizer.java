package dev.seance.core.source;

import java.util.ArrayList;
import java.util.List;

import dev.seance.core.ParseException;
import dev.seance.core.SeanceException;
import dev.seance.core.UnsupportedFeatureException;

/**
 * Converts fixed-format COBOL source into Code_Area lines (Req 4).
 *
 * <ul>
 *   <li>Columns 1-6 (sequence area) and everything after column 72 are discarded.</li>
 *   <li>Column 7 is the indicator: {@code * / D d} mark comment lines, {@code -} (continuation) is
 *       unsupported, a space is a normal line, anything else is an error.</li>
 *   <li>Lines shorter than 7 characters, and lines whose code area is all spaces, are blank and are
 *       not returned.</li>
 *   <li>Any tab character is rejected at its exact position.</li>
 * </ul>
 */
public final class SourceNormalizer {

    private static final int INDICATOR_INDEX = 6;  // column 7
    private static final int CODE_START_INDEX = 7; // column 8
    private static final int CODE_END_INDEX = 72;  // exclusive: column 72 is the last code column

    /** Lines normalized before the first error, and that error (null when there is none). */
    public record Result(List<NormalizedLine> lines, SeanceException error) {
    }

    public List<NormalizedLine> normalize(String source) {
        Result r = normalizePartial(source);
        if (r.error() != null) {
            throw r.error();
        }
        return r.lines();
    }

    /**
     * Normalizes up to the first error and returns it instead of throwing, so that the FrontEnd can
     * report an earlier parser error first (Req 19.6).
     */
    public Result normalizePartial(String source) {
        List<NormalizedLine> result = new ArrayList<>();
        int lineNumber = 0;
        int start = 0;
        int length = source.length();
        while (start <= length) {
            int end = start;
            while (end < length && source.charAt(end) != '\n' && source.charAt(end) != '\r') {
                end++;
            }
            lineNumber++;
            String line = source.substring(start, end);
            try {
                normalizeLine(line, lineNumber, result);
            } catch (SeanceException e) {
                return new Result(List.copyOf(result), e);
            }

            if (end >= length) {
                break;
            }
            // Consume the line terminator: \r\n, \n, or \r.
            if (source.charAt(end) == '\r' && end + 1 < length && source.charAt(end + 1) == '\n') {
                start = end + 2;
            } else {
                start = end + 1;
            }
            if (start == length) {
                break; // a trailing terminator does not start a new line
            }
        }
        return new Result(List.copyOf(result), null);
    }

    private static void normalizeLine(String line, int lineNumber, List<NormalizedLine> out) {
        int tab = line.indexOf('\t');
        // A tab in the sequence area precedes the indicator in source order.
        if (tab >= 0 && tab < INDICATOR_INDEX) {
            throw tabError(lineNumber, tab);
        }
        if (line.length() <= INDICATOR_INDEX) {
            return; // shorter than 7 characters: blank line
        }
        char indicator = line.charAt(INDICATOR_INDEX);
        switch (indicator) {
            case '*', '/', 'D', 'd' -> {
                if (tab >= 0) {
                    throw tabError(lineNumber, tab);
                }
                return; // comment or debug line
            }
            case '-' -> throw new UnsupportedFeatureException(
                    "Continuation lines (indicator '-' in column 7) are not supported",
                    lineNumber, INDICATOR_INDEX + 1);
            case ' ' -> {
                // normal line
            }
            case '\t' -> throw tabError(lineNumber, INDICATOR_INDEX);
            default -> throw new ParseException(
                    "Invalid indicator character '" + printable(indicator)
                            + "' in column 7; expected a space, '*', '/', 'D' or '-'",
                    lineNumber, INDICATOR_INDEX + 1);
        }
        if (tab >= 0) {
            throw tabError(lineNumber, tab);
        }
        String code = line.substring(CODE_START_INDEX, Math.min(line.length(), CODE_END_INDEX));
        if (!code.isBlank()) {
            out.add(new NormalizedLine(code, lineNumber));
        }
    }

    private static ParseException tabError(int lineNumber, int index) {
        return new ParseException(
                "Tab characters are not allowed in fixed-format source; use spaces", lineNumber, index + 1);
    }

    static String printable(char c) {
        if (c < 0x20 || c == 0x7f) {
            return String.format("\\u%04x", (int) c);
        }
        return String.valueOf(c);
    }
}
