package dev.seance.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;

/**
 * Feature: java-translator. Properties P1 to P5 for {@link CobolNumeric}: store invariants, an
 * independent oracle, idempotence, ROUNDED against truncation, and the DISPLAY shape.
 */
class CobolNumericProperties {

    /** PIC description: integer digits, decimal digits, signed. */
    record Pic(int i, int d, boolean signed) {
    }

    @Provide
    Arbitrary<Pic> pics() {
        return Arbitraries.integers().between(1, 18).flatMap(total ->
                Arbitraries.integers().between(0, total).flatMap(d ->
                        Arbitraries.of(true, false).map(signed -> new Pic(total - d, d, signed))));
    }

    @Provide
    Arbitrary<BigDecimal> values() {
        BigInteger limit = BigInteger.TEN.pow(40);
        Arbitrary<BigDecimal> random = Combinators.combine(
                        Arbitraries.bigIntegers().between(limit.negate(), limit),
                        Arbitraries.integers().between(-5, 25))
                .as((unscaled, scale) -> new BigDecimal(unscaled, scale));
        Arbitrary<BigDecimal> edges = Arbitraries.of(
                "0", "0.5", "-0.5", "0.05", "-0.05", "9", "99", "999", "10", "100", "1000", "9.995", "-9.995",
                "0.999999999999999999", "99999999999999999999", "-99999999999999999999",
                "100000000000000000000", "0.001", "-0.001").map(BigDecimal::new);
        return Arbitraries.frequencyOf(Tuple.of(8, random), Tuple.of(2, edges));
    }

    // P1 -------------------------------------------------------------------------------------------

    /** Feature: java-translator, Property 1: store invariants. */
    @Property
    void storeKeepsScaleMagnitudeSignAndCanonicalZero(
            @ForAll("pics") Pic pic, @ForAll("values") BigDecimal x, @ForAll boolean rounded) {
        CobolNumeric n = new CobolNumeric(pic.i(), pic.d(), pic.signed());
        if (rounded) {
            n.storeRounded(x);
        } else {
            n.store(x);
        }
        BigDecimal v = n.value();
        assertThat(v.scale()).isEqualTo(pic.d());
        assertThat(v.abs()).isLessThan(BigDecimal.TEN.pow(pic.i()));
        if (!pic.signed()) {
            assertThat(v.signum()).isGreaterThanOrEqualTo(0);
        }
        if (v.signum() == 0) {
            assertThat(v).isEqualTo(BigDecimal.ZERO.setScale(pic.d()));
        }
    }

    // P2 -------------------------------------------------------------------------------------------

    /** Feature: java-translator, Property 2: the store function equals the string-based oracle. */
    @Property
    void fitEqualsTheReferenceStore(
            @ForAll("pics") Pic pic, @ForAll("values") BigDecimal x, @ForAll boolean rounded) {
        BigDecimal actual = CobolNumeric.fit(x, pic.i(), pic.d(), pic.signed(), rounded);
        String expected = ReferenceStore.fit(x.toPlainString(), pic.i(), pic.d(), pic.signed(), rounded);
        assertThat(actual.toPlainString())
                .as("fit(%s, i=%d, d=%d, signed=%s, rounded=%s)", x.toPlainString(), pic.i(), pic.d(),
                        pic.signed(), rounded)
                .isEqualTo(expected);
    }

    @Example
    void referenceStoreMatchesTheProbes() {
        // T3, T8, N1, N4, N5
        assertThat(CobolNumeric.fit(new BigDecimal("105"), 2, 0, false, false)).isEqualByComparingTo("5");
        assertThat(ReferenceStore.fit("105", 2, 0, false, false)).isEqualTo("5");
        assertThat(ReferenceStore.fit("-2.5", 1, 0, true, true)).isEqualTo("-3");
        assertThat(ReferenceStore.fit("-2.5", 1, 0, true, false)).isEqualTo("-2");
        assertThat(ReferenceStore.fit("-0.001", 1, 2, true, false)).isEqualTo("0.00");
        assertThat(ReferenceStore.fit("9.995", 1, 2, false, true)).isEqualTo("0.00");
        assertThat(ReferenceStore.fit("-3", 2, 0, false, false)).isEqualTo("3");
    }

    /** Regression: the oracle kept a fraction digit as an integer digit when i = 0 (found by P2). */
    @Example
    void zeroIntegerDigitsKeepsOnlyTheFraction() {
        assertThat(ReferenceStore.fit("0.5", 0, 1, true, true)).isEqualTo("0.5");
        assertThat(ReferenceStore.fit("0.5", 0, 1, true, true))
                .isEqualTo(CobolNumeric.fit(new BigDecimal("0.5"), 0, 1, true, true).toPlainString());
        assertThat(ReferenceStore.fit("5.5", 0, 1, false, false)).isEqualTo("0.5");
    }

    // P3 -------------------------------------------------------------------------------------------

    /** Feature: java-translator, Property 3: storing the held value again changes nothing. */
    @Property
    void storeIsIdempotent(
            @ForAll("pics") Pic pic, @ForAll("values") BigDecimal x, @ForAll boolean rounded,
            @ForAll boolean roundedAgain) {
        CobolNumeric n = new CobolNumeric(pic.i(), pic.d(), pic.signed());
        if (rounded) {
            n.storeRounded(x);
        } else {
            n.store(x);
        }
        BigDecimal before = n.value();
        String shown = n.display();
        if (roundedAgain) {
            n.storeRounded(before);
        } else {
            n.store(before);
        }
        assertThat(n.value()).isEqualTo(before);
        assertThat(n.display()).isEqualTo(shown);
    }

    // P4 -------------------------------------------------------------------------------------------

    /** Feature: java-translator, Property 4: ROUNDED differs from truncation by at most one unit. */
    @Property
    void roundedIsHalfUpAndAtMostOneUnitFromTruncation(@ForAll("pics") Pic pic, @ForAll("values") BigDecimal x) {
        BigDecimal t = CobolNumeric.fit(x, pic.i(), pic.d(), pic.signed(), false);
        BigDecimal r = CobolNumeric.fit(x, pic.i(), pic.d(), pic.signed(), true);

        // In every case ROUNDED is HALF_UP followed by the high-order and unsigned rules.
        BigDecimal half = x.setScale(pic.d(), RoundingMode.HALF_UP).remainder(BigDecimal.TEN.pow(pic.i()));
        if (!pic.signed()) {
            half = half.abs();
        }
        assertThat(r).isEqualByComparingTo(half);

        // When no high-order digit is lost, the two differ by zero or one unit in the last place.
        if (x.abs().compareTo(BigDecimal.TEN.pow(pic.i()).subtract(BigDecimal.ONE)) < 0) {
            BigDecimal unit = BigDecimal.ONE.movePointLeft(pic.d());
            assertThat(r.abs().subtract(t.abs()).abs()).isIn(BigDecimal.ZERO.setScale(pic.d()), unit);
        }
    }

    // P5 -------------------------------------------------------------------------------------------

    /** Feature: java-translator, Property 5: DISPLAY length and shape. */
    @Property
    void displayHasTheDeclaredShape(@ForAll("pics") Pic pic, @ForAll("values") BigDecimal x) {
        CobolNumeric n = new CobolNumeric(pic.i(), pic.d(), pic.signed());
        n.store(x);
        String shown = n.display();
        int expectedLength = pic.i() + pic.d() + (pic.d() > 0 ? 1 : 0) + (pic.signed() ? 1 : 0);
        assertThat(shown).hasSize(expectedLength);
        String regex = (pic.signed() ? "[+-]" : "") + "\\d{" + pic.i() + "}" + (pic.d() > 0 ? "\\.\\d{" + pic.d() + "}" : "");
        assertThat(shown).matches(regex);
        if (!pic.signed()) {
            assertThat(shown).doesNotContain("-", "+");
        }
        // The text read back as a number is the stored value.
        assertThat(new BigDecimal(shown.startsWith("+") ? shown.substring(1) : shown))
                .isEqualByComparingTo(n.value());
        assertThat(n.digits()).hasSize(pic.i());
    }
}
