package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.ast.NumericPic;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.TreeSet;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/** Feature: equivalence-checker. The numeric line domain against brute force. */
class NumericDomainProperties {

    private static final String ALPHABET = "0123456789.+-";

    @Provide
    Arbitrary<NumericPic> smallPics() {
        return Combinators.combine(Arbitraries.integers().between(1, 4), Arbitraries.integers().between(0, 3),
                Arbitraries.of(true, false)).as((i, d, signed) -> new NumericPic(i, d, signed))
                .filter(p -> p.intDigits() + p.decDigits() <= 4);
    }

    @Provide
    Arbitrary<NumericPic> widePics() {
        return Combinators.combine(Arbitraries.integers().between(1, 18), Arbitraries.integers().between(0, 17),
                Arbitraries.of(true, false)).as(net.jqwik.api.Tuple::of)
                .filter(t -> t.get1() + t.get2() <= 18)
                .map(t -> new NumericPic(t.get1(), t.get2(), t.get3()));
    }

    private static BigDecimal parse(String line) {
        String text = line.replace("-.", "-0.").replaceFirst("^\\.", "0.").replaceFirst("^\\+", "");
        if (text.endsWith(".")) {
            text += "0";
        }
        return new BigDecimal(text);
    }

    /** Every valid line over the alphabet, up to the PIC's length, as the set of values they denote. */
    private static final java.util.Map<NumericPic, TreeSet<BigDecimal>> BRUTE_FORCE = new java.util.concurrent.ConcurrentHashMap<>();

    /** A copy, because callers remove values. */
    private static TreeSet<BigDecimal> bruteForce(NumericPic pic) {
        return new TreeSet<>(BRUTE_FORCE.computeIfAbsent(pic, NumericDomainProperties::enumerate));
    }

    private static TreeSet<BigDecimal> enumerate(NumericPic pic) {
        int length = pic.intDigits() + pic.decDigits();
        TreeSet<BigDecimal> values = new TreeSet<>(Comparator.naturalOrder());
        List<String> current = new ArrayList<>(List.of(""));
        for (int n = 1; n <= length; n++) {
            List<String> next = new ArrayList<>();
            for (String prefix : current) {
                for (char c : ALPHABET.toCharArray()) {
                    next.add(prefix + c);
                }
            }
            for (String line : next) {
                if (LineValidity.isValid(pic, line)) {
                    values.add(parse(line));
                }
            }
            current = next;
        }
        return values;
    }

    /** Feature: equivalence-checker, Property 19: The numeric domain matches brute force. */
    @Property(tries = 100)
    void theDomainMatchesBruteForce(@ForAll("smallPics") NumericPic pic, @ForAll boolean divisorTarget,
                                    @ForAll long seed) {
        TreeSet<BigDecimal> expected = bruteForce(pic);
        if (divisorTarget) {
            expected.removeIf(v -> v.signum() == 0);
        }
        NumericDomain domain = new NumericDomain(pic, divisorTarget);

        // stratum counts: the domain holds exactly the values that some valid line denotes
        assertThat(domain.size()).isEqualTo(BigInteger.valueOf(expected.size()));

        // every draw is one of them; for small domains every value is reached
        Random random = new Random(seed);
        TreeSet<BigDecimal> seen = new TreeSet<>();
        int draws = 1_500;
        for (int n = 0; n < draws; n++) {
            BigDecimal drawn = parse(domain.uniform(random));
            assertThat(expected).as("uniform draw " + drawn + " for " + pic).contains(drawn);
            seen.add(drawn);
        }
        if (expected.size() <= 60) {
            assertThat(seen).as("every value of a small domain is drawn").isEqualTo(expected);
        }
        for (int n = 0; n < 500; n++) {
            BigDecimal drawn = parse(domain.line(random));
            assertThat(expected).as("line " + drawn).contains(drawn);
        }

        // boundary items: fixed ones are in the set, nonzero for a divisor target, and the extremes are present
        for (String key : domain.boundaryKeys()) {
            if (!key.startsWith("random")) {
                BigDecimal value = parse(key);
                assertThat(expected).as("boundary " + key).contains(value);
                if (divisorTarget) {
                    assertThat(value.signum()).isNotZero();
                }
            }
        }
        List<BigDecimal> boundaryValues = domain.boundaryKeys().stream().filter(k -> !k.startsWith("random"))
                .map(NumericDomainProperties::parse).toList();
        assertThat(boundaryValues).contains(expected.last());
        BigDecimal smallestPositive = expected.stream().filter(v -> v.signum() > 0).findFirst().orElseThrow();
        assertThat(boundaryValues).contains(smallestPositive);
        if (expected.first().signum() < 0 || !divisorTarget) {
            assertThat(boundaryValues).contains(expected.first());
        }
        if (pic.signed()) {
            expected.stream().filter(v -> v.signum() < 0).reduce((a, b) -> b)
                    .ifPresent(closest -> assertThat(boundaryValues).contains(closest));
        }
    }

    /** Feature: equivalence-checker, Property 19 (wide): every drawn text is a Valid_Input_Line. */
    @Property(tries = 100)
    void everyDrawnLineIsValid(@ForAll("widePics") NumericPic pic, @ForAll boolean divisorTarget, @ForAll long seed) {
        NumericDomain domain = new NumericDomain(pic, divisorTarget);
        Random random = new Random(seed);
        for (int n = 0; n < 300; n++) {
            String drawn = domain.uniform(random);
            assertThat(LineValidity.isValid(pic, drawn)).as(pic + " uniform '" + drawn + "'").isTrue();
            String line = domain.line(random);
            assertThat(LineValidity.isValid(pic, line)).as(pic + " line '" + line + "'").isTrue();
            assertThat(line).doesNotStartWith("+");
            if (divisorTarget) {
                assertThat(parse(line).signum()).isNotZero();
            }
        }
    }
}