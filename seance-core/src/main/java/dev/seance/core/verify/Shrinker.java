package dev.seance.core.verify;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Looks for a smaller Test_Input that still gives a MISMATCH. Every candidate changes one line, stays a valid
 * input line and has a strictly smaller {@link #measure Input_Measure}, so the greedy search ends even without
 * the time budget.
 */
final class Shrinker {

    /** The two outcomes of one Test_Input. */
    record Pair(RunOutcome cobol, RunOutcome java) {
    }

    /** Runs one input on both sides with the given timeout; empty when the run was cut by the budget. */
    @FunctionalInterface
    interface BothRunner {
        Optional<Pair> run(TestInput input, Duration timeout);
    }

    /**
     * @param best         the smallest failing input found (the original when nothing was accepted)
     * @param outcomes     the outcomes of the last accepted candidate; empty when nothing was accepted
     * @param budgetExhausted the search stopped because the budget ran out
     */
    record ShrinkResult(TestInput best, Optional<Pair> outcomes, int candidatesTried, int candidatesAccepted,
                        boolean budgetExhausted) {
    }

    private final InputSchema schema;
    private final Duration budget;
    private final Duration perRunTimeout;

    Shrinker(InputSchema schema, Duration budget, Duration perRunTimeout) {
        this.schema = schema;
        this.budget = budget;
        this.perRunTimeout = perRunTimeout;
    }

    // ---- the Input_Measure ----

    /** The sum over all lines; line {@code j} belongs to entry {@code j mod |schema|}. */
    static BigInteger measure(InputSchema schema, TestInput input) {
        BigInteger total = BigInteger.ZERO;
        List<String> lines = input.lines();
        for (int j = 0; j < lines.size(); j++) {
            total = total.add(lineMeasure(schema.entryForLine(j), lines.get(j)));
        }
        return total;
    }

    /**
     * Numeric: {@code 2 * |v| * 10^d + (v < 0 ? 1 : 0)} with d the decimal digits of the target. The empty line of
     * a fraction-only target: 0. Alphanumeric: the length.
     */
    static BigInteger lineMeasure(SchemaEntry entry, String line) {
        if (entry.pic() instanceof dev.seance.core.ast.AlphanumericPic) {
            return BigInteger.valueOf(line.length());
        }
        dev.seance.core.ast.NumericPic pic = (dev.seance.core.ast.NumericPic) entry.pic();
        BigDecimal v = value(line);
        if (v == null) {
            return BigInteger.ZERO;
        }
        BigInteger magnitude = v.abs().movePointRight(pic.decDigits()).multiply(BigDecimal.valueOf(2))
                .setScale(0, RoundingMode.CEILING).toBigIntegerExact();
        return v.signum() < 0 ? magnitude.add(BigInteger.ONE) : magnitude;
    }

    /** The value of a numeric line, or null for the empty line and text that is not a number. */
    private static BigDecimal value(String line) {
        if (line.isEmpty()) {
            return null;
        }
        String text = line.startsWith("+") ? line.substring(1) : line;
        text = text.replace("-.", "-0.").replaceFirst("^\\.", "0.");
        if (text.endsWith(".")) {
            text = text + "0";
        }
        try {
            return new BigDecimal(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ---- candidates ----

    /** Strictly smaller, valid replacements for one line, most aggressive first. */
    static List<String> candidates(SchemaEntry entry, String line) {
        if (entry.fractionOnly()) {
            return List.of();
        }
        Set<String> out = new LinkedHashSet<>();
        if (entry.pic() instanceof dev.seance.core.ast.AlphanumericPic) {
            if (!line.isEmpty()) {
                out.add("");
                out.add(line.substring(0, line.length() / 2));
                out.add(line.substring(0, line.length() - 1));
            }
        } else {
            numericCandidates((dev.seance.core.ast.NumericPic) entry.pic(), entry, line, out);
        }
        BigInteger current = lineMeasure(entry, line);
        List<String> result = new ArrayList<>();
        for (String c : out) {
            if (c.equals(line) || !LineValidity.isValid(entry, c) || lineMeasure(entry, c).compareTo(current) >= 0) {
                continue;
            }
            if (entry.divisorTarget() && isZero(c)) {
                continue;
            }
            result.add(c);
        }
        return result;
    }

    private static boolean isZero(String line) {
        BigDecimal v = value(line);
        return v != null && v.signum() == 0;
    }

    private static void numericCandidates(dev.seance.core.ast.NumericPic pic, SchemaEntry entry, String line,
                                          Set<String> out) {
        BigDecimal v = value(line);
        if (v == null || v.signum() == 0) {
            return;
        }
        int scale = Math.max(0, v.stripTrailingZeros().scale());
        out.add(entry.divisorTarget()
                ? NumericDomain.canonical(new BigDecimal(BigInteger.ONE, pic.decDigits()))
                : "0");
        out.add(NumericDomain.canonical(v.setScale(0, RoundingMode.DOWN)));
        if (scale > 0) {
            out.add(NumericDomain.canonical(v.setScale(scale - 1, RoundingMode.DOWN)));
        }
        out.add(NumericDomain.canonical(v.divide(BigDecimal.valueOf(2)).setScale(scale, RoundingMode.DOWN)));
        BigDecimal unit = new BigDecimal(BigInteger.ONE, scale);
        out.add(NumericDomain.canonical(v.signum() > 0 ? v.subtract(unit) : v.add(unit)));
        out.add(NumericDomain.canonical(v.abs()));
    }

    // ---- the search ----

    /**
     * Greedy search: for each line, the first candidate that still mismatches is taken, and the pass repeats
     * until nothing improves or the budget ends.
     */
    ShrinkResult shrink(TestInput failing, BothRunner runBoth) {
        if (budget.isZero() || budget.isNegative()) {
            return new ShrinkResult(failing, Optional.empty(), 0, 0, true);
        }
        long deadline = System.nanoTime() + budget.toNanos();
        TestInput best = failing;
        Optional<Pair> bestOutcomes = Optional.empty();
        int tried = 0;
        int accepted = 0;
        boolean improved;
        do {
            improved = false;
            for (int j = 0; j < best.lines().size(); j++) {
                SchemaEntry entry = schema.entryForLine(j);
                for (String candidate : candidates(entry, best.lines().get(j))) {
                    long remaining = deadline - System.nanoTime();
                    if (remaining <= 0) {
                        return new ShrinkResult(best, bestOutcomes, tried, accepted, true);
                    }
                    List<String> lines = new ArrayList<>(best.lines());
                    lines.set(j, candidate);
                    TestInput attempt = new TestInput(lines);
                    tried++;
                    Duration timeout = Duration.ofNanos(Math.min(perRunTimeout.toNanos(), remaining));
                    Optional<Pair> outcomes = runBoth.run(attempt, timeout);
                    if (outcomes.isPresent() && RunComparator.compare(outcomes.get().cobol(), outcomes.get().java())
                            .kind() == ComparisonKind.MISMATCH) {
                        best = attempt;
                        bestOutcomes = outcomes;
                        accepted++;
                        improved = true;
                        break;
                    }
                }
            }
        } while (improved);
        return new ShrinkResult(best, bestOutcomes, tried, accepted, false);
    }
}
