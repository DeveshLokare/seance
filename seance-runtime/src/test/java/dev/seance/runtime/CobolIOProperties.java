package dev.seance.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;

/** Feature: java-translator, Property 11: ACCEPT round trip. */
class CobolIOProperties {

    /** A decimal value with up to 7 integer digits and 5 decimals, in its plain text form. */
    @Provide
    Arbitrary<BigDecimal> values() {
        BigInteger limit = BigInteger.TEN.pow(12);
        return Combinators.combine(
                        Arbitraries.bigIntegers().between(limit.negate(), limit),
                        Arbitraries.integers().between(0, 5))
                .as((unscaled, scale) -> new BigDecimal(unscaled, scale));
    }

    @Provide
    Arbitrary<String> lineText() {
        return Arbitraries.chars().range('\u0000', '\u00ff').filter(c -> c != '\n')
                .array(char[].class).ofMaxSize(60).map(String::new);
    }

    /**
     * Feature: java-translator, Property 11: a value written as plain text, with random trailing
     * spaces and a {@code \n} or {@code \r\n} ending, is accepted unchanged. The field is declared as
     * long as the text (ACCEPT cuts the line to the field length), so nothing is cut.
     */
    @Property
    void plainTextIsAcceptedUnchanged(
            @ForAll("values") BigDecimal value, @ForAll boolean crlf, @ForAll @IntRange(min = 0, max = 3) int pad,
            @ForAll boolean signedField) {
        String text = value.toPlainString();
        int d = value.scale();
        int size = text.length() + pad;
        CobolNumeric n = new CobolNumeric(size - d, d, signedField || value.signum() < 0, "1");
        accept(text + " ".repeat(pad) + (crlf ? "\r\n" : "\n"), n);
        assertThat(n.value()).isEqualByComparingTo(value);
    }

    /** Unsigned fields keep the absolute value of an accepted negative number. */
    @Property
    void negativeTextIntoUnsignedFieldKeepsTheMagnitude(@ForAll("values") BigDecimal value) {
        BigDecimal negative = value.abs().negate();
        String text = negative.toPlainString();
        int d = negative.scale();
        CobolNumeric n = new CobolNumeric(text.length() - d, d, false);
        accept(text + "\n", n);
        assertThat(n.value()).isEqualByComparingTo(value.abs());
    }
    /** Feature: java-translator, Property 11: alphanumeric lines are stored as {@code store} would. */
    @Property
    void alphanumericLinesAreStoredWithTheStoreRules(
            @ForAll("lineText") String line, @ForAll @IntRange(min = 1, max = 80) int n) {
        CobolAlphanumeric actual = new CobolAlphanumeric(n, "initial");
        CobolIO.bind(new ByteArrayInputStream((line + "\n").getBytes(StandardCharsets.ISO_8859_1)),
                new ByteArrayOutputStream());
        CobolIO.acceptInto(actual);
        CobolAlphanumeric expected = new CobolAlphanumeric(n);
        expected.store(line);
        assertThat(actual.value()).isEqualTo(expected.value());
    }

    private static void accept(String stdin, CobolNumeric target) {
        CobolIO.bind(new ByteArrayInputStream(stdin.getBytes(StandardCharsets.ISO_8859_1)),
                new ByteArrayOutputStream());
        CobolIO.acceptInto(target);
    }
}
