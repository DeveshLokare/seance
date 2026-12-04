package dev.seance.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CobolMathTest {

    @Test
    void divideReproducesProbeT4() {
        // COMPUTE X = 1 / 3 * 3 into 9V99, with and without ROUNDED
        BigDecimal x = CobolMath.divide(bd("1"), bd("3")).multiply(bd("3"));
        assertThat(CobolNumeric.fit(x, 1, 2, false, false)).isEqualByComparingTo("0.99");
        assertThat(CobolNumeric.fit(x, 1, 2, false, true)).isEqualByComparingTo("1.00");
        // COMPUTE Y = 10 / 3 * 3 into S9V9
        BigDecimal y = CobolMath.divide(bd("10"), bd("3")).multiply(bd("3"));
        assertThat(CobolNumeric.fit(y, 1, 1, true, false)).isEqualByComparingTo("9.9");
        // COMPUTE R ROUNDED = 2 / 3 into 9V9
        assertThat(CobolNumeric.fit(CobolMath.divide(bd("2"), bd("3")), 1, 1, false, true))
                .isEqualByComparingTo("0.7");
    }

    @Test
    void divideTruncatesTo38SignificantDigits() {
        BigDecimal q = CobolMath.divide(bd("1"), bd("3"));
        assertThat(q.precision()).isEqualTo(38);
        assertThat(q.toPlainString()).isEqualTo("0." + "3".repeat(38));
        assertThat(CobolMath.divide(bd("-2"), bd("3")).toPlainString()).isEqualTo("-0." + "6".repeat(38));
    }

    @Test
    void divideByZeroThrowsSizeError() {
        assertThatThrownBy(() -> CobolMath.divide(bd("5"), bd("0"))).isInstanceOf(SizeError.class);
        assertThatThrownBy(() -> CobolMath.divide(bd("0"), bd("0.00"))).isInstanceOf(SizeError.class);
    }

    @ParameterizedTest
    @CsvSource({
            "2,10,1024",              // N18
            "0,0,1",                  // N18b
            "1.5,2,2.25",             // N18
            "10,40,10000000000000000000000000000000000000000",
            "-2,3,-8",
            "7,0,1",
    })
    void powerIsExact(String base, long exponent, String expected) {
        assertThat(CobolMath.power(bd(base), exponent)).isEqualByComparingTo(expected);
    }

    @Test
    void powerOfTwoToThe100IsExactAndStoresByTruncation() {
        BigDecimal p = CobolMath.power(bd("2"), 100);
        assertThat(p.toPlainString()).isEqualTo("1267650600228229401496703205376");
        assertThat(CobolNumeric.fit(p, 18, 0, false, false)).isEqualByComparingTo("229401496703205376");
    }

    @Test
    void powerRejectsNegativeExponents() {
        assertThatThrownBy(() -> CobolMath.power(bd("2"), -1)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({
            "3,3",
            "0,0",
            "-3,0",           // N12: a negative count runs zero times
            "2.7,2",          // truncated (cobc rejects a decimal count, so only a safety rule)
            "0.9,0",
            "-0.5,0",
            "99,99",
    })
    void timesCount(String count, long expected) {
        assertThat(CobolMath.timesCount(bd(count))).isEqualTo(expected);
    }

    @Test
    void timesCountClampsHugeCounts() {
        assertThat(CobolMath.timesCount(bd("99999999999999999999"))).isEqualTo(Long.MAX_VALUE);
    }

    @Test
    void decimalAndZero() {
        assertThat(CobolMath.decimal("007").toPlainString()).isEqualTo("7");
        assertThat(CobolMath.decimal("+4.0")).isEqualByComparingTo("4");
        assertThat(CobolMath.decimal("-3")).isEqualByComparingTo("-3");
        assertThat(CobolMath.ZERO.signum()).isZero();
    }

    @Test
    void stopRunIsOneSharedInstanceWithoutStackTrace() {
        Throwable first = catchRaise();
        Throwable second = catchRaise();
        assertThat(first).isInstanceOf(StopRun.class).isSameAs(second);
        assertThat(first.getStackTrace()).isEmpty();
        assertThat(first.getMessage()).isNull();
    }

    @Test
    void sizeErrorHasNoStackTrace() {
        assertThat(new SizeError().getStackTrace()).isEmpty();
    }

    private static Throwable catchRaise() {
        try {
            StopRun.raise();
            return null;
        } catch (StopRun stop) {
            return stop;
        }
    }

    private static BigDecimal bd(String s) {
        return new BigDecimal(s);
    }
}
