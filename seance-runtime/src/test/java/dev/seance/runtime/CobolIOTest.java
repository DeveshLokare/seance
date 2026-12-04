package dev.seance.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Rows come from the probes T6, T9, N10, N19, N19b and N19c. */
class CobolIOTest {

    private ByteArrayOutputStream out;

    private void bind(String stdin) {
        bind(stdin.getBytes(StandardCharsets.ISO_8859_1));
    }

    private void bind(byte[] stdin) {
        out = new ByteArrayOutputStream();
        CobolIO.bind(new ByteArrayInputStream(stdin), out);
    }

    private String stdout() {
        return out.toString(StandardCharsets.ISO_8859_1);
    }

    @AfterEach
    void restore() {
        CobolIO.bind(System.in, System.out);
    }

    // ---------------------------------------------------------------- DISPLAY

    @Test
    void displayWritesOperandsWithoutSeparatorThenNewline() {
        bind("");
        CobolNumeric n = new CobolNumeric(3, 0, false, "7");
        CobolAlphanumeric a = new CobolAlphanumeric(5, "AB");
        CobolIO.display("LIT", a, n, "12.5", "0", " ", "|");
        assertThat(stdout()).isEqualTo("LITAB   00712.50 |\n"); // N10
    }

    @Test
    void displayNoAdvancingJoinsTheNextDisplay() {
        bind("");
        CobolIO.displayNoAdvancing("NA");
        CobolIO.display("NEXT");
        CobolIO.displayNoAdvancing("X");
        CobolIO.displayNoAdvancing("Y");
        CobolIO.display("Z");
        assertThat(stdout()).isEqualTo("NANEXT\nXYZ\n");
    }

    @Test
    void displayOfNoOperandsIsAnEmptyLine() {
        bind("");
        CobolIO.display();
        assertThat(stdout()).isEqualTo("\n");
    }

    @Test
    void displayRejectsUnknownOperands() {
        bind("");
        assertThatThrownBy(() -> CobolIO.display(42)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CobolIO.display((Object) null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void bytesFrom0x80To0xffRoundTrip() {
        byte[] all = new byte[128];
        for (int k = 0; k < 128; k++) {
            all[k] = (byte) (0x80 + k);
        }
        bind(concat(all, new byte[] {'\n'}));
        CobolAlphanumeric a = new CobolAlphanumeric(128);
        CobolIO.acceptInto(a);
        out = new ByteArrayOutputStream();
        CobolIO.bind(new ByteArrayInputStream(new byte[0]), out);
        CobolIO.display(a);
        byte[] written = out.toByteArray();
        assertThat(written).hasSize(129);
        for (int k = 0; k < 128; k++) {
            assertThat(written[k]).isEqualTo(all[k]);
        }
    }

    // ---------------------------------------------------------------- ACCEPT into alphanumeric

    @Test
    void acceptKeepsACarriageReturnBeforeTheNewline() {
        bind("AB\r\n");
        CobolAlphanumeric x = new CobolAlphanumeric(10);
        CobolIO.acceptInto(x);
        assertThat(x.value()).isEqualTo("AB\r       "); // T9 on Linux
    }

    @Test
    void acceptCutsAlphanumericTextToTheFieldLength() {
        bind("ABCDEF\n");
        CobolAlphanumeric x = new CobolAlphanumeric(3);
        CobolIO.acceptInto(x);
        assertThat(x.value()).isEqualTo("ABC"); // N19c
    }

    @Test
    void acceptAtEndOfFileFillsAlphanumericWithSpacesAndNumericWithZero() {
        bind("");
        CobolAlphanumeric a = new CobolAlphanumeric(5, "KEEP1");
        CobolNumeric n = new CobolNumeric(3, 0, false, "444");
        CobolIO.acceptInto(a);
        CobolIO.acceptInto(n);
        assertThat(a.value()).isEqualTo("     "); // T6
        assertThat(n.display()).isEqualTo("000");
    }

    @Test
    void lastLineWithoutNewlineIsStillRead() {
        bind("ABC");
        CobolAlphanumeric a = new CobolAlphanumeric(5);
        CobolIO.acceptInto(a);
        assertThat(a.value()).isEqualTo("ABC  ");
    }

    @Test
    void emptyLineClearsAnAlphanumericFieldAndZeroesANumericOne() {
        bind("\n\n");
        CobolAlphanumeric a = new CobolAlphanumeric(3, "XYZ");
        CobolNumeric n = new CobolNumeric(3, 0, false, "333");
        CobolIO.acceptInto(a);
        CobolIO.acceptInto(n);
        assertThat(a.value()).isEqualTo("   ");
        assertThat(n.display()).isEqualTo("000");
    }

    @Test
    void successiveAcceptsReadSuccessiveLines() {
        bind("one\ntwo\n");
        CobolAlphanumeric a = new CobolAlphanumeric(3);
        CobolAlphanumeric b = new CobolAlphanumeric(3);
        CobolIO.acceptInto(a);
        CobolIO.acceptInto(b);
        assertThat(a.value() + b.value()).isEqualTo("onetwo");
    }

    // ---------------------------------------------------------------- ACCEPT into numeric

    @ParameterizedTest(name = "[{index}] ACCEPT ''{1}'' into S9(9)V99 -> {2}")
    @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, value = {
            // N19b: the grammar with a field wide enough that nothing is cut
            "1|5-|+000000000.00",
            "2|+ 5|+000000005.00",
            "3|1 2|+000000012.00",
            "4|1.2.3|+000000000.00",
            "5|,5|+000000005.00",
            "6|5,|+000000005.00",
            "7|+.5|+000000000.50",
            "8|-.5|-000000000.50",
            "9|1,234.5|+000001234.50",
            "10|1,2,3|+000000123.00",
            "11|12  |+000000012.00",
            "12|  -7|-000000007.00",
            "13|0x10|+000000000.00",
            "14|.|+000000000.00",
            "15|+|+000000000.00",
            "16|-|+000000000.00",
            "17|1234567890123|+345678901.00",
            "18|4 2|+000000042.00",
            "19|1.5.|+000000000.00",
            "20|- 5|-000000005.00",
            "21|5 -|+000000000.00",
            "22|-5-|+000000000.00",
            "23|+-5|+000000000.00",
            "24|abc|+000000000.00",
            "25|1e3|+000000000.00",
            "26|--5|+000000000.00",
            "27|5.|+000000005.00",
            "28|007|+000000007.00",
            "29|-0|+000000000.00",
            "30||+000000000.00",
    })
    void acceptNumericFollowsTheGnuCobolGrammar(int row, String line, String expected) {
        bind((line == null ? "" : line) + "\n");
        CobolNumeric n = new CobolNumeric(9, 2, true, "99");
        CobolIO.acceptInto(n);
        assertThat(n.display()).isEqualTo(expected);
    }

    @ParameterizedTest(name = "[{index}] ACCEPT ''{3}'' into PIC {2}")
    @CsvSource(delimiter = '|', value = {
            // T6 and T9
            "3|0|false|abc|000",
            "3|0|false|4.5x|004",       // cut to "4.5"
            "3|0|false|-5\r|005",        // sign dropped by the unsigned store
            "3|2|false|12.345|012.34",   // cut to "12.34"
            "3|2|false|1234\r|234.00",   // cut to "1234\r"
            // N19c
            "3|0|false|123456|123",
            "5|0|false|42\r|00042",
            "3|0|true|-12345|-012",
            // N19: S9(5)V99 is seven characters long
            "5|2|true|12345678901234567890|+34567.00",
            "5|2|true|1,5|+00015.00",
    })
    void acceptNumericIsCutToTheFieldLength(int i, int d, boolean signed, String line, String expected) {
        bind(line.replace("\\r", "\r") + "\n");
        CobolNumeric n = new CobolNumeric(i, d, signed);
        CobolIO.acceptInto(n);
        assertThat(n.display()).isEqualTo(expected);
    }

    @Test
    void acceptStoresWithTheStoreRulesAndOverwritesTheValue() {
        bind("1234\n");
        CobolNumeric n = new CobolNumeric(3, 2, false, "5");
        CobolIO.acceptInto(n);
        assertThat(n.display()).isEqualTo("234.00");
    }

    @Test
    void parseNumericGrammar() {
        assertThat(CobolIO.parseNumeric("+5")).contains(new BigDecimal("5"));
        assertThat(CobolIO.parseNumeric(" -1,2.50 ")).contains(new BigDecimal("-12.50"));
        assertThat(CobolIO.parseNumeric(".5")).contains(new BigDecimal(".5"));
        assertThat(CobolIO.parseNumeric("5.")).contains(new BigDecimal("5"));
        assertThat(CobolIO.parseNumeric("")).isEqualTo(Optional.empty());
        assertThat(CobolIO.parseNumeric("1e3")).isEqualTo(Optional.empty());
        assertThat(CobolIO.parseNumeric("+-5")).isEqualTo(Optional.empty());
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] r = new byte[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }
}
