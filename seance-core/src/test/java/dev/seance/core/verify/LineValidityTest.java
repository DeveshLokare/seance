package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.ast.AlphanumericPic;
import dev.seance.core.ast.NumericPic;
import org.junit.jupiter.api.Test;

class LineValidityTest {

    private static boolean valid(NumericPic pic, String line) {
        return LineValidity.isValid(pic, line);
    }

    @Test
    void theEmptyLineIsValidOnlyForAFractionOnlyTarget() {
        assertThat(valid(new NumericPic(0, 1, false), "")).isTrue();
        assertThat(valid(new NumericPic(0, 3, true), "")).isTrue();
        assertThat(valid(new NumericPic(1, 0, false), "")).isFalse();
        assertThat(valid(new NumericPic(3, 2, true), "")).isFalse();
        assertThat(LineValidity.isValid(new AlphanumericPic(4), "")).isTrue();
    }

    @Test
    void fractionOnlyTargetsRejectEveryNonEmptyLine() {
        NumericPic v9 = new NumericPic(0, 1, false);
        assertThat(valid(v9, "5")).isFalse();
        assertThat(valid(v9, ".5")).isFalse();
        assertThat(valid(new NumericPic(0, 1, true), "-.5")).isFalse();
        assertThat(valid(new NumericPic(0, 3, false), ".123")).isFalse();
    }

    @Test
    void signRule() {
        assertThat(valid(new NumericPic(3, 0, true), "-12")).isTrue();
        assertThat(valid(new NumericPic(3, 0, true), "+12")).isTrue();
        assertThat(valid(new NumericPic(3, 0, false), "-12")).isFalse();
        assertThat(valid(new NumericPic(3, 0, false), "+12")).isFalse();
    }

    @Test
    void lengthAndDigitCounts() {
        NumericPic pic = new NumericPic(3, 2, false);   // 9(3)V99: at most 5 characters
        assertThat(valid(pic, "999.9")).isTrue();
        assertThat(valid(pic, "999.99")).isFalse();     // 6 characters, the ACCEPT would cut it
        assertThat(valid(pic, "99.99")).isTrue();
        assertThat(valid(pic, "1000")).isFalse();       // four integer digits
        assertThat(valid(pic, ".123")).isFalse();       // three decimal digits
        assertThat(valid(pic, "5.")).isTrue();
        assertThat(valid(pic, ".5")).isTrue();
        assertThat(valid(pic, ".")).isFalse();
        assertThat(valid(pic, "1e3")).isFalse();
        assertThat(valid(pic, "1.2.3")).isFalse();
        assertThat(valid(pic, " 5")).isFalse();
    }

    @Test
    void alphanumericLengthAndCharacterRange() {
        AlphanumericPic pic = new AlphanumericPic(3);
        assertThat(LineValidity.isValid(pic, "ABC")).isTrue();
        assertThat(LineValidity.isValid(pic, "ABCD")).isFalse();
        assertThat(LineValidity.isValid(pic, " ~ ")).isTrue();
        assertThat(LineValidity.isValid(pic, "A\tB")).isFalse();
        assertThat(LineValidity.isValid(pic, "\u007f")).isFalse();
        assertThat(LineValidity.isValid(pic, "\u00e9")).isFalse();
    }
}