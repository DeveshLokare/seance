package dev.seance.core.verify;

import dev.seance.core.ast.NumericPic;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * The lines that a numeric ACCEPT target can take exactly. For {@code PIC [S]9(i)V9(d)} let {@code L = i + d},
 * the length GnuCOBOL cuts the line to. The expressible set E is every value whose canonical text (no {@code +},
 * no leading zeros, no trailing decimal zeros, no {@code -0}) fits in L characters, i integer digits and d
 * decimal digits. It is split into disjoint strata by sign and minimal scale, so a uniform draw and the
 * boundary values are exact. Only for targets with at least one integer digit.
 */
final class NumericDomain {

    /** One stratum: all values of one sign with exactly {@code scale} significant decimal digits. */
    private record Stratum(boolean negative, int scale, int aMax, BigInteger count) {

        /** The idx-th value (0-based) of the stratum. */
        BigDecimal element(BigInteger idx) {
            BigDecimal value;
            if (scale == 0) {
                value = new BigDecimal(idx.add(BigInteger.ONE));
            } else {
                BigInteger perInteger = BigInteger.valueOf(9).multiply(BigInteger.TEN.pow(scale - 1));
                BigInteger[] qr = idx.divideAndRemainder(perInteger);
                BigInteger[] hl = qr[1].divideAndRemainder(BigInteger.valueOf(9));
                BigInteger fraction = hl[0].multiply(BigInteger.TEN).add(hl[1]).add(BigInteger.ONE);
                value = new BigDecimal(qr[0]).add(new BigDecimal(fraction, scale));
            }
            return negative ? value.negate() : value;
        }

        BigDecimal largest() {
            return element(count.subtract(BigInteger.ONE));
        }

        BigDecimal smallest() {
            return element(BigInteger.ZERO);
        }
    }

    /** A boundary item; some draw a random element when picked. */
    private interface Item {
        String text(Random random);
    }

    private final NumericPic pic;
    private final boolean divisorTarget;
    private final List<Stratum> strata = new ArrayList<>();
    private final BigInteger totalWeight;
    private final List<Item> boundary;
    private final List<BigDecimal> constants;

    NumericDomain(NumericPic pic, boolean divisorTarget) {
        this(pic, divisorTarget, List.of());
    }

    /** {@code constants}: the numbers the program compares with; each, and its two neighbours, is a boundary item. */
    NumericDomain(NumericPic pic, boolean divisorTarget, List<BigDecimal> constants) {
        if (pic.intDigits() < 1) {
            throw new IllegalArgumentException("A fraction-only PIC has no numeric domain: " + pic);
        }
        this.pic = pic;
        this.divisorTarget = divisorTarget;
        this.constants = List.copyOf(constants);
        int length = pic.intDigits() + pic.decDigits();
        for (int g = 0; g <= (pic.signed() ? 1 : 0); g++) {
            for (int s = 0; s <= pic.decDigits(); s++) {
                int aMax = Math.min(pic.intDigits(), length - g - (s > 0 ? s + 1 : 0));
                if (aMax < 0) {
                    continue;
                }
                BigInteger power = BigInteger.TEN.pow(aMax);
                BigInteger count = s == 0
                        ? power.subtract(BigInteger.ONE)
                        : power.multiply(BigInteger.valueOf(9)).multiply(BigInteger.TEN.pow(s - 1));
                if (count.signum() > 0) {
                    strata.add(new Stratum(g == 1, s, aMax, count));
                }
            }
        }
        BigInteger weight = divisorTarget ? BigInteger.ZERO : BigInteger.ONE;
        for (Stratum stratum : strata) {
            weight = weight.add(stratum.count());
        }
        this.totalWeight = weight;
        this.boundary = buildBoundary();
    }

    // ---- canonical text ----

    /** The one canonical spelling of a value. */
    static String canonical(BigDecimal value) {
        if (value.signum() == 0) {
            return "0";
        }
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() < 0) {
            stripped = stripped.setScale(0);
        }
        String text = stripped.abs().toPlainString();
        if (text.startsWith("0.")) {
            text = text.substring(1);
        }
        return stripped.signum() < 0 ? "-" + text : text;
    }

    /** Whether the canonical text of {@code value} is a valid line for this target. */
    boolean expressible(BigDecimal value) {
        if (divisorTarget && value.signum() == 0) {
            return false;
        }
        return LineValidity.isValid(pic, canonical(value));
    }

    // ---- uniform draw ----

    /** The number of values in E (without zero for a Divisor_Target). */
    BigInteger size() {
        return totalWeight;
    }

    /** A uniform element of E (without zero for a Divisor_Target), as canonical text. */
    String uniform(Random random) {
        BigInteger r = randomBelow(random, totalWeight);
        if (!divisorTarget) {
            if (r.signum() == 0) {
                return "0";
            }
            r = r.subtract(BigInteger.ONE);
        }
        for (Stratum stratum : strata) {
            if (r.compareTo(stratum.count()) < 0) {
                return canonical(stratum.element(r));
            }
            r = r.subtract(stratum.count());
        }
        throw new IllegalStateException("draw outside the domain");
    }

    /** Uniform in [0, bound) from {@code nextLong()} draws, by rejection. */
    static BigInteger randomBelow(Random random, BigInteger bound) {
        if (bound.signum() <= 0) {
            throw new IllegalArgumentException("bound must be positive");
        }
        if (bound.equals(BigInteger.ONE)) {
            return BigInteger.ZERO;
        }
        int bits = bound.bitLength();
        while (true) {
            BigInteger candidate = BigInteger.ZERO;
            int collected = 0;
            while (collected < bits) {
                candidate = candidate.shiftLeft(64).or(unsigned(random.nextLong()));
                collected += 64;
            }
            candidate = candidate.and(BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE));
            if (candidate.compareTo(bound) < 0) {
                return candidate;
            }
        }
    }

    private static BigInteger unsigned(long value) {
        BigInteger b = BigInteger.valueOf(value);
        return value < 0 ? b.add(BigInteger.ONE.shiftLeft(64)) : b;
    }

    // ---- the line for one input ----

    /** One line: a boundary item when {@code nextBoolean()} is true, otherwise a uniform element. */
    String line(Random random) {
        if (random.nextBoolean()) {
            return boundary.get(random.nextInt(boundary.size())).text(random);
        }
        return uniform(random);
    }

    // ---- boundary set ----

    /** The boundary values as fixed texts and random items, in their fixed order. Exposed for tests. */
    List<String> boundaryKeys() {
        return new ArrayList<>(boundaryMap.keySet());
    }

    private Map<String, Item> boundaryMap;

    private List<Item> buildBoundary() {
        Map<String, Item> items = new LinkedHashMap<>();
        if (!divisorTarget) {
            addFixed(items, BigDecimal.ZERO);
        }
        List<Stratum> positive = strata.stream().filter(s -> !s.negative()).toList();
        List<Stratum> negative = strata.stream().filter(Stratum::negative).toList();

        // largest and one unit inside
        Stratum top = positive.stream().max((a, b) -> a.largest().compareTo(b.largest())).orElse(null);
        if (top != null) {
            BigDecimal max = top.largest();
            addFixed(items, max);
            addFixed(items, max.subtract(unit(top.scale())));
        }
        // smallest and one unit inside
        if (!negative.isEmpty()) {
            Stratum bottom = negative.stream().min((a, b) -> a.largest().compareTo(b.largest())).orElseThrow();
            BigDecimal min = bottom.largest();
            addFixed(items, min);
            addFixed(items, min.add(unit(bottom.scale())));
        } else {
            addFixed(items, BigDecimal.ZERO);
            positive.stream().max((a, b) -> Integer.compare(a.scale(), b.scale()))
                    .ifPresent(s -> addFixed(items, s.smallest()));
        }
        // one unit away from zero
        positive.stream().max((a, b) -> Integer.compare(a.scale(), b.scale()))
                .ifPresent(s -> addFixed(items, s.smallest()));
        negative.stream().max((a, b) -> Integer.compare(a.scale(), b.scale()))
                .ifPresent(s -> addFixed(items, s.smallest()));
        // ends in 5
        for (Stratum s : positive) {
            addFixed(items, new BigDecimal(BigInteger.valueOf(5), s.scale()));
            addRandomFive(items, s);
        }
        // negatives
        if (!negative.isEmpty()) {
            addFixed(items, BigDecimal.ONE.negate());
            addRandomOf(items, "neg", negative);
            for (Stratum s : negative) {
                addFixed(items, new BigDecimal(BigInteger.valueOf(-5), s.scale()));
                addRandomFive(items, s);
            }
        }
        // The constants of the program's conditions and their neighbours: where a branch decision changes.
        BigDecimal unit = unit(pic.decDigits());
        for (BigDecimal constant : constants) {
            addFixed(items, constant);
            addFixed(items, constant.subtract(unit));
            addFixed(items, constant.add(unit));
        }
        if (items.isEmpty()) {
            throw new IllegalStateException("empty boundary set for " + pic);
        }
        boundaryMap = items;
        return new ArrayList<>(items.values());
    }

    private static BigDecimal unit(int scale) {
        return new BigDecimal(BigInteger.ONE, scale);
    }

    private void addFixed(Map<String, Item> items, BigDecimal value) {
        if (!expressible(value)) {
            return;
        }
        String text = canonical(value);
        items.putIfAbsent(text, random -> text);
    }

    private void addRandomOf(Map<String, Item> items, String key, List<Stratum> from) {
        BigInteger total = from.stream().map(Stratum::count).reduce(BigInteger.ZERO, BigInteger::add);
        items.putIfAbsent("random:" + key, random -> {
            BigInteger r = randomBelow(random, total);
            for (Stratum s : from) {
                if (r.compareTo(s.count()) < 0) {
                    return canonical(s.element(r));
                }
                r = r.subtract(s.count());
            }
            throw new IllegalStateException("draw outside the stratum");
        });
    }

    /** A random element of the stratum whose last digit is 5. */
    private void addRandomFive(Map<String, Item> items, Stratum s) {
        String key = "random5:" + (s.negative() ? "-" : "+") + s.scale();
        if (s.scale() == 0) {
            // integers n = 10 q + 5 with n < 10^aMax; needs aMax >= 1
            if (s.aMax() < 1) {
                return;
            }
            BigInteger groups = BigInteger.TEN.pow(s.aMax() - 1);
            items.putIfAbsent(key, random -> {
                BigDecimal n = new BigDecimal(randomBelow(random, groups).multiply(BigInteger.TEN).add(BigInteger.valueOf(5)));
                return canonical(s.negative() ? n.negate() : n);
            });
        } else {
            BigInteger integers = BigInteger.TEN.pow(s.aMax());
            BigInteger highs = BigInteger.TEN.pow(s.scale() - 1);
            items.putIfAbsent(key, random -> {
                BigInteger n = randomBelow(random, integers);
                BigInteger high = randomBelow(random, highs);
                BigInteger fraction = high.multiply(BigInteger.TEN).add(BigInteger.valueOf(5));
                BigDecimal v = new BigDecimal(n).add(new BigDecimal(fraction, s.scale()));
                return canonical(s.negative() ? v.negate() : v);
            });
        }
    }
}
