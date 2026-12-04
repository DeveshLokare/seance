package dev.seance.runtime;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/** Arithmetic helpers for generated code. Everything is {@link BigDecimal}; never double or float. */
public final class CobolMath {

    public static final BigDecimal ZERO = BigDecimal.ZERO;

    private static final MathContext DIVISION = new MathContext(38, RoundingMode.DOWN);

    private CobolMath() {
    }

    /** A numeric literal exactly as written. */
    public static BigDecimal decimal(String literal) {
        return new BigDecimal(literal);
    }

    /**
     * The quotient truncated to 38 significant digits (probe T4: {@code 1 / 3 * 3} gives 0.99).
     *
     * @throws SizeError when the divisor is zero
     */
    public static BigDecimal divide(BigDecimal dividend, BigDecimal divisor) {
        if (divisor.signum() == 0) {
            throw new SizeError();
        }
        return dividend.divide(divisor, DIVISION);
    }

    /** {@code base ** exponent} for a non-negative exponent, exact; {@code 0 ** 0} is 1 (probe N18b). */
    public static BigDecimal power(BigDecimal base, long exponent) {
        if (exponent < 0) {
            throw new IllegalArgumentException("negative exponent: " + exponent);
        }
        if (exponent > 999_999_999) {
            throw new SizeError();
        }
        return base.pow((int) exponent);
    }

    /**
     * The number of passes of {@code PERFORM n TIMES}: the integer part of the count, and zero for a
     * negative count (probe N12).
     */
    public static long timesCount(BigDecimal count) {
        if (count.signum() <= 0) {
            return 0;
        }
        BigDecimal whole = count.setScale(0, RoundingMode.DOWN);
        return whole.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) > 0 ? Long.MAX_VALUE : whole.longValueExact();
    }
}
