package dev.seance.runtime;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * A numeric field {@code PIC [S]9(i)[V9(d)]} with USAGE DISPLAY.
 *
 * <p>The value is always a {@link BigDecimal} with scale exactly {@code d}. Every store follows
 * GnuCOBOL: fractional digits are truncated (or rounded half away from zero with ROUNDED), high-order
 * integer digits are dropped, an unsigned field keeps the absolute value, and zero has one form.
 */
public final class CobolNumeric implements Comparable<CobolNumeric> {

    private final int integerDigits;
    private final int decimalDigits;
    private final boolean signed;
    private BigDecimal value;

    public CobolNumeric(int integerDigits, int decimalDigits, boolean signed) {
        this.integerDigits = integerDigits;
        this.decimalDigits = decimalDigits;
        this.signed = signed;
        if (integerDigits < 0 || decimalDigits < 0 || integerDigits + decimalDigits < 1
                || integerDigits + decimalDigits > 18) {
            throw new IllegalArgumentException("invalid digit counts " + integerDigits + "/" + decimalDigits);
        }
        this.value = BigDecimal.ZERO.setScale(decimalDigits);
    }

    public CobolNumeric(int integerDigits, int decimalDigits, boolean signed, String initial) {
        this(integerDigits, decimalDigits, signed, new BigDecimal(initial));
    }

    public CobolNumeric(int integerDigits, int decimalDigits, boolean signed, BigDecimal initial) {
        this(integerDigits, decimalDigits, signed);
        store(initial);
    }

    /** Stores {@code x}, truncating extra decimals. */
    public void store(BigDecimal x) {
        value = fit(x, integerDigits, decimalDigits, signed, false);
    }

    /** Stores {@code x} with ROUNDED: half away from zero. */
    public void storeRounded(BigDecimal x) {
        value = fit(x, integerDigits, decimalDigits, signed, true);
    }

    /**
     * The pure store function.
     *
     * <p>Rounding happens before the high-order digits are dropped, so {@code 9.995} ROUNDED into
     * {@code 9V99} gives {@code 10.00} and then {@code 0.00} (probe N4).
     */
    public static BigDecimal fit(BigDecimal x, int i, int d, boolean signed, boolean rounded) {
        BigDecimal r = x.setScale(d, rounded ? RoundingMode.HALF_UP : RoundingMode.DOWN);
        r = r.remainder(BigDecimal.TEN.pow(i));
        if (!signed) {
            r = r.abs();
        }
        if (r.signum() == 0) {
            return BigDecimal.ZERO.setScale(d);
        }
        return r.setScale(d);
    }

    public BigDecimal value() {
        return value;
    }

    /** The DISPLAY form: sign (signed items), integer digits, then {@code .} and decimals when {@code d > 0}. */
    public String display() {
        String all = value.abs().unscaledValue().toString();
        int total = integerDigits + decimalDigits;
        StringBuilder sb = new StringBuilder(total + 3);
        if (signed) {
            sb.append(value.signum() < 0 ? '-' : '+');
        }
        for (int k = all.length(); k < total; k++) {
            sb.append('0');
        }
        sb.append(all);
        if (decimalDigits > 0) {
            sb.insert(sb.length() - decimalDigits, '.');
        }
        return sb.toString();
    }

    /** The integer digits, zero padded, without sign or decimal point (for MOVE to alphanumeric). */
    public String digits() {
        String all = value.abs().unscaledValue().toString();
        int total = integerDigits + decimalDigits;
        StringBuilder sb = new StringBuilder(total);
        for (int k = all.length(); k < total; k++) {
            sb.append('0');
        }
        sb.append(all);
        return sb.substring(0, integerDigits);
    }

    public int signum() {
        return value.signum();
    }

    public int integerDigits() {
        return integerDigits;
    }

    public int decimalDigits() {
        return decimalDigits;
    }

    public boolean signed() {
        return signed;
    }

    @Override
    public int compareTo(CobolNumeric other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return display();
    }
}
