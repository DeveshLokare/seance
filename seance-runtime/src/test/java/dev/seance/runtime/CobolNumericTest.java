package dev.seance.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Rows come from the probes in verification/ (Verified_Table T1 to T4, T8, N1, N4, N5). */
class CobolNumericTest {

    private static CobolNumeric field(int i, int d, boolean signed, String initial) {
        return new CobolNumeric(i, d, signed, initial);
    }

    @ParameterizedTest(name = "[{index}] PIC {0}({1}) d={2} signed={3} value {4} -> {5}")
    @CsvSource(delimiter = '|', value = {
            // T1
            "3|2|false|12.5|012.50",
            "0|2|false|0.5|.50",
            "3|0|false|7|007",
            // T2
            "3|0|true|-5|-005",
            "3|0|true|5|+005",
            "3|0|true|0|+000",
            "3|2|true|-1.25|-001.25",
            "0|2|true|-0.5|-.50",
            // N1: negative zero and truncation on construction
            "1|2|true|-0.001|+0.00",
            "3|0|false|12345|345",
            "1|2|false|1.239|1.23",
            "1|2|true|-1.239|-1.23",
            "1|0|false|-5|5",
    })
    void displayFormFollowsGnuCobol(int i, int d, boolean signed, String value, String expected) {
        assertThat(field(i, d, signed, value).display()).isEqualTo(expected);
    }

    @ParameterizedTest(name = "[{index}] store {3} into i={0} d={1} signed={2}, ROUNDED={4} -> {5}")
    @CsvSource(delimiter = '|', value = {
            // T3: high-order truncation
            "2|0|false|105|false|05",
            "2|0|true|-140|false|-40",
            "2|0|false|1000|false|00",
            // T4: intermediate precision
            "1|2|false|0.9999999999999999999999999999999999999|false|0.99",
            "1|1|false|0.6666666666666666666666666666666666667|true|0.7",
            // T8: half away from zero
            "1|0|true|-2.5|true|-3",
            "1|0|true|-2.5|false|-2",
            "1|0|true|2.5|true|+3",
            "1|0|true|2.5|false|+2",
            // N4
            "0|2|false|0.125|true|.13",
            "0|2|true|-0.125|true|-.13",
            "1|2|false|9.995|true|0.00",
            "1|2|false|9.995|false|9.99",
            // N5: unsigned keeps the absolute value
            "2|0|false|-3|false|03",
            "1|0|false|-2.5|true|3",
            "1|0|false|-2.5|false|2",
    })
    void storeRulesFollowGnuCobol(int i, int d, boolean signed, String value, boolean rounded, String expected) {
        CobolNumeric n = new CobolNumeric(i, d, signed);
        if (rounded) {
            n.storeRounded(new BigDecimal(value));
        } else {
            n.store(new BigDecimal(value));
        }
        assertThat(n.display()).isEqualTo(expected);
    }

    @Test
    void valueHasExactlyTheDeclaredScale() {
        CobolNumeric n = new CobolNumeric(3, 2, false);
        assertThat(n.value()).isEqualByComparingTo("0").extracting(BigDecimal::scale).isEqualTo(2);
        n.store(new BigDecimal("1E+2"));
        assertThat(n.value().scale()).isEqualTo(2);
        assertThat(n.value()).isEqualByComparingTo("100");
        n.store(new BigDecimal("7"));
        assertThat(n.value().toPlainString()).isEqualTo("7.00");
    }

    @Test
    void newFieldHoldsZero() {
        assertThat(new CobolNumeric(2, 1, true).display()).isEqualTo("+00.0");
    }

    @Test
    void initialValueUsesTheStoreRules() {
        assertThat(new CobolNumeric(2, 0, false, "123").display()).isEqualTo("23");
        assertThat(new CobolNumeric(1, 1, false, "1.25").display()).isEqualTo("1.2");
        assertThat(new CobolNumeric(1, 1, false, new BigDecimal("2.75")).display()).isEqualTo("2.7");
    }

    @ParameterizedTest
    @CsvSource({"-1,2", "2,-1", "0,0", "10,9", "19,0", "0,19"})
    void rejectsBadDigitCounts(int i, int d) {
        assertThatThrownBy(() -> new CobolNumeric(i, d, false)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void acceptsTheLimits() {
        assertThat(new CobolNumeric(18, 0, false, "999999999999999999").display()).hasSize(18);
        assertThat(new CobolNumeric(0, 18, true).display()).isEqualTo("+.000000000000000000");
        assertThat(new CobolNumeric(1, 0, false).display()).isEqualTo("0");
    }

    @Test
    void digitsAreTheZeroPaddedIntegerDigits() {
        assertThat(field(5, 0, false, "42").digits()).isEqualTo("00042");
        assertThat(field(3, 2, false, "1.5").digits()).isEqualTo("001");
        assertThat(field(0, 2, false, "0.5").digits()).isEmpty();
        assertThat(field(3, 0, true, "-7").digits()).isEqualTo("007");
    }

    @Test
    void comparesByValueAcrossScales() {
        CobolNumeric a = field(3, 2, false, "5");
        CobolNumeric b = field(1, 0, false, "5");
        CobolNumeric c = field(2, 1, true, "-5");
        assertThat(a.compareTo(b)).isZero();
        assertThat(c.compareTo(a)).isNegative();
        assertThat(a.compareTo(c)).isPositive();
    }

    @Test
    void signumAndAccessors() {
        CobolNumeric n = field(3, 2, true, "-1.25");
        assertThat(n.signum()).isEqualTo(-1);
        assertThat(n.integerDigits()).isEqualTo(3);
        assertThat(n.decimalDigits()).isEqualTo(2);
        assertThat(n.signed()).isTrue();
        assertThat(n).hasToString("-001.25");
    }

    @Test
    void roundedCarryIntoDroppedDigit() {
        CobolNumeric n = new CobolNumeric(1, 2, false);
        n.storeRounded(new BigDecimal("9.995"));
        assertThat(n.display()).isEqualTo("0.00");
    }

    @Test
    void fitIsPure() {
        BigDecimal x = new BigDecimal("123.456");
        assertThat(CobolNumeric.fit(x, 2, 1, false, false)).isEqualByComparingTo("23.4");
        assertThat(CobolNumeric.fit(x, 2, 1, false, true)).isEqualByComparingTo("23.5");
        assertThat(x).isEqualByComparingTo("123.456");
    }
}
