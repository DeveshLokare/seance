package dev.seance.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;

/** Feature: java-translator. Properties P5 (length), P6 (store) and P13 (compare). */
class CobolAlphanumericProperties {

    @Provide
    Arbitrary<String> latin1() {
        return Arbitraries.chars().range('\u0000', '\u00ff').array(char[].class).ofMaxSize(400)
                .map(String::new);
    }

    @Provide
    Arbitrary<String> spaceHeavy() {
        return Arbitraries.strings().withChars('A', 'B', ' ', '0').ofMaxLength(8);
    }

    /** Feature: java-translator, Property 5: DISPLAY length is n. */
    @Property
    void displayLengthIsTheDeclaredLength(@ForAll("latin1") String s, @ForAll @IntRange(min = 1, max = 300) int n) {
        CobolAlphanumeric f = new CobolAlphanumeric(n);
        f.store(s);
        assertThat(f.display()).hasSize(n);
    }

    /** Feature: java-translator, Property 6: store keeps the prefix and pads with spaces. */
    @Property
    void storeKeepsThePrefixAndPads(@ForAll("latin1") String s, @ForAll @IntRange(min = 1, max = 300) int n) {
        CobolAlphanumeric f = new CobolAlphanumeric(n);
        f.store(s);
        String kept = s.substring(0, Math.min(n, s.length()));
        assertThat(f.value()).hasSize(n);
        assertThat(f.value()).startsWith(kept);
        assertThat(f.value().substring(kept.length())).matches(" *");
    }

    /** Feature: java-translator, Property 13: compare is the padded String comparison. */
    @Property
    void compareMatchesPaddedStringComparison(@ForAll("spaceHeavy") String a, @ForAll("spaceHeavy") String b) {
        int length = Math.max(a.length(), b.length());
        String pa = a + " ".repeat(length - a.length());
        String pb = b + " ".repeat(length - b.length());
        assertThat(Integer.signum(CobolAlphanumeric.compare(a, b))).isEqualTo(Integer.signum(pa.compareTo(pb)));
        boolean differOnlyByTrailingSpaces = a.stripTrailing().equals(b.stripTrailing());
        assertThat(CobolAlphanumeric.compare(a, b) == 0).isEqualTo(differOnlyByTrailingSpaces);
    }

    @Property
    void compareIsAntisymmetric(@ForAll("latin1") String a, @ForAll("latin1") String b) {
        assertThat(Integer.signum(CobolAlphanumeric.compare(a, b)))
                .isEqualTo(-Integer.signum(CobolAlphanumeric.compare(b, a)));
    }
}
