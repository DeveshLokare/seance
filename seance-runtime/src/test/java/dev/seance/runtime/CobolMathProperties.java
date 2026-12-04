package dev.seance.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.BigInteger;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/** Feature: java-translator, Property 12: division precision. */
class CobolMathProperties {

    @Provide
    Arbitrary<BigDecimal> decimals() {
        BigInteger limit = BigInteger.TEN.pow(25);
        return Combinators.combine(
                        Arbitraries.bigIntegers().between(limit.negate(), limit),
                        Arbitraries.integers().between(0, 12))
                .as((unscaled, scale) -> new BigDecimal(unscaled, scale));
    }

    @Provide
    Arbitrary<BigDecimal> nonZeroDecimals() {
        return decimals().filter(d -> d.signum() != 0);
    }

    /** Feature: java-translator, Property 12: the quotient is the exact quotient cut to 38 digits. */
    @Property
    void divideIsLongDivisionTruncatedTo38Digits(
            @ForAll("decimals") BigDecimal a, @ForAll("nonZeroDecimals") BigDecimal b) {
        assertThat(CobolMath.divide(a, b)).isEqualByComparingTo(new BigDecimal(longDivision(a, b, 38)));
    }

    /**
     * Test-side long division on integers: scale both operands to integers, then produce decimal
     * digits one at a time until 38 significant digits have been written.
     */
    static String longDivision(BigDecimal a, BigDecimal b, int significant) {
        int shift = Math.max(a.scale(), b.scale());
        BigInteger num = a.movePointRight(shift).toBigIntegerExact().abs();
        BigInteger den = b.movePointRight(shift).toBigIntegerExact().abs();
        boolean negative = (a.signum() * b.signum()) < 0;
        BigInteger[] qr = num.divideAndRemainder(den);
        String whole = qr[0].toString();
        BigInteger rem = qr[1];
        StringBuilder frac = new StringBuilder();
        int digits = qr[0].signum() == 0 ? 0 : whole.length();
        boolean leading = qr[0].signum() == 0;
        // Fractional digits until the significant digit budget is used up.
        while (rem.signum() != 0 && digits < significant) {
            rem = rem.multiply(BigInteger.TEN);
            BigInteger[] step = rem.divideAndRemainder(den);
            char c = (char) ('0' + step[0].intValue());
            frac.append(c);
            rem = step[1];
            if (leading && c == '0') {
                continue;
            }
            leading = false;
            digits++;
        }
        boolean zero = qr[0].signum() == 0 && frac.chars().allMatch(c -> c == '0');
        String text = whole + (frac.length() > 0 ? "." + frac : "");
        return negative && !zero ? "-" + text : text;
    }
}
