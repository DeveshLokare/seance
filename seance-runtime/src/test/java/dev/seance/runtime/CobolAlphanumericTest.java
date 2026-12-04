package dev.seance.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Rows come from the probes N2, N3 and N11. */
class CobolAlphanumericTest {

    @Test
    void newFieldIsAllSpaces() {
        assertThat(new CobolAlphanumeric(4).value()).isEqualTo("    ");
    }

    @Test
    void rejectsLengthBelowOne() {
        assertThatThrownBy(() -> new CobolAlphanumeric(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CobolAlphanumeric(-3, "x")).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest(name = "[{index}] X({0}) <- ''{1}'' = [{2}]")
    @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, value = {
            "3|ABCDEFG|ABC",      // N2: truncated on the right
            "5|AB|AB   ",         // N2: padded on the right
            "3|ABC|ABC",
            "3||   ",
            "8|HEL|HEL     ",
    })
    void storeTruncatesAndPads(int n, String text, String expected) {
        CobolAlphanumeric f = new CobolAlphanumeric(n);
        f.store(text == null ? "" : text);
        assertThat(f.value()).isEqualTo(expected);
        assertThat(f.display()).isEqualTo(expected);
        assertThat(f).hasToString(expected);
        assertThat(f.length()).isEqualTo(n);
    }

    @Test
    void initialValueIsStoredWithTheSameRules() {
        assertThat(new CobolAlphanumeric(3, "ABCDE").value()).isEqualTo("ABC");
        assertThat(new CobolAlphanumeric(6, "AB").value()).isEqualTo("AB    ");
    }

    @Test
    void fillWithSpacesAndZeros() {
        CobolAlphanumeric f = new CobolAlphanumeric(4, "XXXX");
        f.fill('0');
        assertThat(f.value()).isEqualTo("0000");
        f.fill(' ');
        assertThat(f.value()).isEqualTo("    ");
    }

    @Test
    void displayKeepsTrailingSpaces() {
        assertThat(new CobolAlphanumeric(5, "AB").display()).isEqualTo("AB   ");
    }

    @Test
    void storesTheDigitStringOfANumericItem() {
        CobolAlphanumeric f = new CobolAlphanumeric(3);
        f.store(new CobolNumeric(5, 0, false, "42").digits());
        assertThat(f.value()).isEqualTo("000"); // N3: 00042 cut to three characters
    }

    @ParameterizedTest(name = "[{index}] compare ''{0}'' with ''{1}'' -> {2}")
    @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, value = {
            "AB|AB  |0",        // N11: trailing spaces do not matter
            "AB|AB|0",
            "ABC|AB |1",        // 'C' > ' '
            "AB |ABC|-1",
            "a|B|1",            // ASCII: lowercase after uppercase
            "000|0000|-1",      // N11: ZERO expansion is the caller's job; 000 vs 0000 differ
            "|   |0",
    })
    void compareIsPaddedAndByCode(String a, String b, int sign) {
        assertThat(Integer.signum(CobolAlphanumeric.compare(a == null ? "" : a, b == null ? "" : b)))
                .isEqualTo(sign);
    }

    @Test
    void comparesCharactersAbove127ByCode() {
        assertThat(CobolAlphanumeric.compare("\u00e9", "z")).isPositive();
        assertThat(CobolAlphanumeric.compare("\u00ff", "\u0080")).isPositive();
    }

    @Test
    void keepsCharactersFrom0x80To0xff() {
        CobolAlphanumeric f = new CobolAlphanumeric(3, "\u0080\u00ff");
        assertThat(f.value()).isEqualTo("\u0080\u00ff ");
    }
}
