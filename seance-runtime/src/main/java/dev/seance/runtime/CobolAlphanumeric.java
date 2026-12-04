package dev.seance.runtime;

/** An alphanumeric field {@code PIC X(n)}: fixed length, left-justified, padded with spaces. */
public final class CobolAlphanumeric {

    private final int length;
    private String value;

    public CobolAlphanumeric(int length) {
        if (length < 1) {
            throw new IllegalArgumentException("length must be at least 1: " + length);
        }
        this.length = length;
        this.value = " ".repeat(length);
    }

    public CobolAlphanumeric(int length, String initial) {
        this(length);
        store(initial);
    }

    /** Keeps the first {@code n} characters and pads on the right with spaces. */
    public void store(String text) {
        if (text.length() >= length) {
            value = text.substring(0, length);
        } else {
            value = text + " ".repeat(length - text.length());
        }
    }

    /** SPACES fills with {@code ' '}, ZERO fills with {@code '0'}. */
    public void fill(char c) {
        value = String.valueOf(c).repeat(length);
    }

    /** Always exactly {@link #length()} characters. */
    public String value() {
        return value;
    }

    public String display() {
        return value;
    }

    public int length() {
        return length;
    }

    /**
     * Compares two values after padding the shorter with spaces, character by character by code
     * (ISO-8859-1 maps each byte to one char, so this is GnuCOBOL's byte-wise comparison).
     */
    public static int compare(String a, String b) {
        int n = Math.max(a.length(), b.length());
        for (int k = 0; k < n; k++) {
            char x = k < a.length() ? a.charAt(k) : ' ';
            char y = k < b.length() ? b.charAt(k) : ' ';
            if (x != y) {
                return x < y ? -1 : 1;
            }
        }
        return 0;
    }

    @Override
    public String toString() {
        return value;
    }
}
