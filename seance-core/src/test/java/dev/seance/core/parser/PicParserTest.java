package dev.seance.core.parser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import dev.seance.core.ParseException;
import dev.seance.core.SeanceException;
import dev.seance.core.UnsupportedFeatureException;
import dev.seance.core.ast.AlphanumericPic;
import dev.seance.core.ast.NumericPic;

class PicParserTest {

    private final PicParser parser = new PicParser();

    @ParameterizedTest
    @CsvSource({
            "9(3)99V9(2), 5, 2, false",
            "S9(5)V99,    5, 2, true",
            "9,           1, 0, false",
            "999,         3, 0, false",
            "S9,          1, 0, true",
            "V99,         0, 2, false",
            "SV9,         0, 1, true",
            "9V,          1, 0, false",
            "s9(3)v9,     3, 1, true",
            "9(18),       18, 0, false",
            "9(010),      10, 0, false",
    })
    void numericPics(String pic, int intDigits, int decDigits, boolean signed) {
        assertThat(parser.parse(pic, 1, 1)).isEqualTo(new NumericPic(intDigits, decDigits, signed));
    }

    @ParameterizedTest
    @CsvSource({"x(10), 10", "X, 1", "XXX, 3", "X(2)XX(3), 6"})
    void alphanumericPics(String pic, int length) {
        assertThat(parser.parse(pic, 1, 1)).isEqualTo(new AlphanumericPic(length));
    }

    private void assertUnsupported(String pic, String messagePart) {
        assertThatThrownBy(() -> parser.parse(pic, 7, 23))
                .isExactlyInstanceOf(UnsupportedFeatureException.class)
                .hasMessageContaining(messagePart)
                .satisfies(e -> {
                    assertThat(((SeanceException) e).line()).isEqualTo(7);
                    assertThat(((SeanceException) e).column()).isEqualTo(23);
                });
    }

    private void assertParseError(String pic) {
        assertThatThrownBy(() -> parser.parse(pic, 7, 23))
                .isExactlyInstanceOf(ParseException.class)
                .satisfies(e -> {
                    assertThat(((SeanceException) e).line()).isEqualTo(7);
                    assertThat(((SeanceException) e).column()).isEqualTo(23);
                });
    }

    @ParameterizedTest
    @CsvSource({
            "ZZ9,      'Z'",
            "$$9,      '$'",
            "'9,999',  ','",
            "9.99,     '.'",
            "99CR,     'C'",
            "99DB,     'D'",
            "99B9,     'B'",
            "990,      '0'",
            "99/99,    '/'",
            "A(3),     'A'",
            "9P,       'P'",
    })
    void editedAndUnknownSymbolsAreUnsupportedAndNamed(String pic, String symbol) {
        assertUnsupported(pic, symbol);
    }

    @Test
    void misplacedOrDuplicateSAndDuplicateVAreUnsupported() {
        assertUnsupported("9S", "'S'");
        assertUnsupported("SS9", "'S'");
        assertUnsupported("9V9V9", "'V'");
    }

    @ParameterizedTest
    @ValueSource(strings = {"X9", "9X", "SX", "XV", "X(3)9(2)", "VX"})
    void mixingXWithNumericSymbolsIsUnsupported(String pic) {
        assertUnsupported(pic, "mixing 'X'");
    }

    @Test
    void moreThanEighteenDigitsIsUnsupported() {
        assertUnsupported("9(19)", "18");
        assertUnsupported("9(10)V9(9)", "18");
        assertUnsupported("9(99999999999)", "18");
    }

    @ParameterizedTest
    @ValueSource(strings = {"9(0)", "X(00)", "9(3", "X(", "9(A)", "9()", "9(-1)", "S", "V", "SV", ""})
    void malformedPicsAreParseErrors(String pic) {
        assertParseError(pic);
    }
}
