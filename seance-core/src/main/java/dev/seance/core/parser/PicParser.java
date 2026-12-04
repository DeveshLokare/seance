package dev.seance.core.parser;

import java.util.Locale;

import dev.seance.core.ParseException;
import dev.seance.core.UnsupportedFeatureException;
import dev.seance.core.ast.AlphanumericPic;
import dev.seance.core.ast.NumericPic;
import dev.seance.core.ast.TypedPic;

/**
 * Converts a PIC character string into a {@link TypedPic} (Req 6). Supported symbols: {@code 9},
 * leading {@code S}, one {@code V}, {@code X}, and repetition {@code 9(n)} / {@code X(n)}. Every error
 * is reported at the position of the PIC string.
 */
public final class PicParser {

    public static final int MAX_DIGITS = 18;
    /** Upper bound for an alphanumeric length; keeps lengths far below int overflow. */
    public static final int MAX_ALPHANUMERIC_LENGTH = 1_000_000;

    public TypedPic parse(String pic, int line, int column) {
        String s = pic.toUpperCase(Locale.ROOT);
        if (s.isEmpty()) {
            throw new ParseException("Empty PIC string", line, column);
        }
        boolean signed = false;
        boolean seenV = false;
        boolean seenNumeric = false; // any of 9, S, V
        boolean seenX = false;
        long intDigits = 0;
        long decDigits = 0;
        long xCount = 0;

        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            switch (c) {
                case 'S' -> {
                    if (seenX) {
                        throw mixed(pic, line, column);
                    }
                    if (signed) {
                        throw new UnsupportedFeatureException(
                                "PIC " + pic + ": more than one 'S' is not supported", line, column);
                    }
                    if (i != 0) {
                        throw new UnsupportedFeatureException(
                                "PIC " + pic + ": 'S' is only supported as the first symbol", line, column);
                    }
                    signed = true;
                    seenNumeric = true;
                    i++;
                    rejectRepetition(s, i, 'S', pic, line, column);
                }
                case 'V' -> {
                    if (seenX) {
                        throw mixed(pic, line, column);
                    }
                    if (seenV) {
                        throw new UnsupportedFeatureException(
                                "PIC " + pic + ": more than one 'V' is not supported", line, column);
                    }
                    seenV = true;
                    seenNumeric = true;
                    i++;
                    rejectRepetition(s, i, 'V', pic, line, column);
                }
                case '9', 'X' -> {
                    if (c == '9' && seenX || c == 'X' && seenNumeric) {
                        throw mixed(pic, line, column);
                    }
                    i++;
                    long count = 1;
                    if (i < s.length() && s.charAt(i) == '(') {
                        int close = s.indexOf(')', i + 1);
                        if (close < 0) {
                            throw new ParseException("PIC " + pic + ": unclosed '(' in repetition count", line, column);
                        }
                        String digits = s.substring(i + 1, close);
                        if (digits.isEmpty() || !digits.chars().allMatch(ch -> ch >= '0' && ch <= '9')) {
                            throw new ParseException("PIC " + pic + ": repetition count '" + digits
                                    + "' must be a positive whole number", line, column);
                        }
                        String trimmed = digits.replaceFirst("^0+", "");
                        if (trimmed.isEmpty()) {
                            throw new ParseException("PIC " + pic + ": repetition count must not be zero", line, column);
                        }
                        count = trimmed.length() > 9 ? Long.MAX_VALUE / 4 : Long.parseLong(trimmed);
                        i = close + 1;
                    }
                    if (c == 'X') {
                        seenX = true;
                        xCount += count;
                        if (xCount > MAX_ALPHANUMERIC_LENGTH) {
                            throw new ParseException("PIC " + pic + ": alphanumeric length exceeds "
                                    + MAX_ALPHANUMERIC_LENGTH, line, column);
                        }
                    } else {
                        seenNumeric = true;
                        if (seenV) {
                            decDigits += count;
                        } else {
                            intDigits += count;
                        }
                        if (intDigits + decDigits > MAX_DIGITS) {
                            throw new UnsupportedFeatureException("PIC " + pic + " has more than " + MAX_DIGITS
                                    + " digits; at most " + MAX_DIGITS + " are supported", line, column);
                        }
                    }
                }
                case '(' -> throw new UnsupportedFeatureException(
                        "PIC " + pic + ": repetition '(' is only supported after '9' or 'X'", line, column);
                default -> throw new UnsupportedFeatureException(
                        "PIC " + pic + ": PIC symbol '" + c + "' is not supported"
                                + (isEditingSymbol(c) ? " (edited PICs are not supported)" : ""),
                        line, column);
            }
        }
        if (seenX) {
            return new AlphanumericPic((int) xCount);
        }
        if (intDigits + decDigits == 0) {
            throw new ParseException("PIC " + pic + ": a numeric PIC needs at least one '9'", line, column);
        }
        return new NumericPic((int) intDigits, (int) decDigits, signed);
    }

    private static void rejectRepetition(String s, int i, char symbol, String pic, int line, int column) {
        if (i < s.length() && s.charAt(i) == '(') {
            throw new UnsupportedFeatureException(
                    "PIC " + pic + ": repetition of '" + symbol + "' is not supported", line, column);
        }
    }

    private static UnsupportedFeatureException mixed(String pic, int line, int column) {
        return new UnsupportedFeatureException(
                "PIC " + pic + ": mixing 'X' with '9', 'S' or 'V' is not supported", line, column);
    }

    private static boolean isEditingSymbol(char c) {
        return "Z$,.CDB0/+-*P".indexOf(c) >= 0;
    }
}
