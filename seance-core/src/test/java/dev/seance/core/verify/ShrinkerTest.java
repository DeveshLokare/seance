package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.ast.AlphanumericPic;
import dev.seance.core.ast.NumericPic;
import dev.seance.core.ast.TypedPic;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ShrinkerTest {

    private static SchemaEntry entry(TypedPic pic, boolean divisor) {
        return new SchemaEntry(0, "T", pic, 1, divisor, false);
    }

    private static final Duration T = Duration.ofSeconds(5);

    // ---- measure and candidates ----

    @Test
    void measureOfNumericAndAlphanumericLines() {
        InputSchema schema = new InputSchema(List.of(entry(new NumericPic(3, 2, true), false),
                new SchemaEntry(1, "X", new AlphanumericPic(10), 2, false, false)));
        assertThat(Shrinker.measure(schema, TestInput.of("-12.75", "ABCD"))).isEqualTo(BigInteger.valueOf(2555));
        assertThat(Shrinker.measure(schema, TestInput.of("12.75", ""))).isEqualTo(BigInteger.valueOf(2550));
        assertThat(Shrinker.measure(schema, TestInput.of("0", ""))).isEqualTo(BigInteger.ZERO);
        // the line index cycles through the entries
        assertThat(Shrinker.measure(schema, TestInput.of("1", "AB", "2", "C")))
                .isEqualTo(BigInteger.valueOf(200 + 2 + 400 + 1));
    }

    @Test
    void fractionOnlyEmptyLineHasMeasureZeroAndNoCandidates() {
        SchemaEntry e = entry(new NumericPic(0, 1, false), false);
        assertThat(Shrinker.lineMeasure(e, "")).isEqualTo(BigInteger.ZERO);
        assertThat(Shrinker.candidates(e, "")).isEmpty();
    }

    @Test
    void candidatesForANegativeDecimal() {
        SchemaEntry e = entry(new NumericPic(4, 2, true), false);   // 6 characters fit "-12.75"
        assertThat(Shrinker.candidates(e, "-12.75")).containsExactly("0", "-12", "-12.7", "-6.37", "-12.74", "12.75");
    }

    @Test
    void candidatesForAFraction() {
        SchemaEntry e = entry(new NumericPic(1, 1, false), false);
        assertThat(Shrinker.candidates(e, ".5")).containsExactly("0", ".2", ".4");
    }

    @Test
    void candidatesForAnAlphanumericLine() {
        SchemaEntry e = entry(new AlphanumericPic(10), false);
        assertThat(Shrinker.candidates(e, "ABCD")).containsExactly("", "AB", "ABC");
        assertThat(Shrinker.candidates(e, "A")).containsExactly("");
        assertThat(Shrinker.candidates(e, "")).isEmpty();
    }

    @Test
    void zeroLinesHaveNoCandidates() {
        assertThat(Shrinker.candidates(entry(new NumericPic(3, 0, false), false), "0")).isEmpty();
    }

    @Test
    void aDivisorTargetNeverShrinksToZero() {
        SchemaEntry e = entry(new NumericPic(3, 1, false), true);
        assertThat(Shrinker.candidates(e, "5")).containsExactly(".1", "2", "4");
        assertThat(Shrinker.candidates(e, "1")).containsExactly(".1");
        for (String line : List.of("5", "1", "12.5", "999.9", ".1")) {
            for (String c : Shrinker.candidates(e, line)) {
                assertThat(new BigDecimal(c.replaceFirst("^\\.", "0.")).signum()).as(c).isNotZero();
            }
        }
    }

    @Test
    void everyCandidateIsValidAndStrictlySmaller() {
        List<SchemaEntry> entries = List.of(entry(new NumericPic(3, 2, true), false),
                entry(new NumericPic(1, 0, false), false), entry(new NumericPic(2, 3, true), true));
        for (SchemaEntry e : entries) {
            for (String line : List.of("999.9", "-999", "5", "-.1", "12.5", "-99.99", "7")) {
                if (!LineValidity.isValid(e, line)) {
                    continue;
                }
                for (String c : Shrinker.candidates(e, line)) {
                    assertThat(LineValidity.isValid(e, c)).as(c).isTrue();
                    assertThat(Shrinker.lineMeasure(e, c)).as(line + " -> " + c)
                            .isLessThan(Shrinker.lineMeasure(e, line));
                }
            }
        }
    }

    // ---- the search ----

    private static InputSchema oneNumber() {
        return new InputSchema(List.of(entry(new NumericPic(3, 0, false), false)));
    }

    private static RunOutcome ok(String s) {
        return new RunOutcome(OutcomeKind.COMPLETED, s);
    }

    /** Mismatches whenever the first line is 5 or more. */
    private static Shrinker.BothRunner atLeastFive(List<TestInput> log) {
        return (input, timeout) -> {
            log.add(input);
            boolean bad = Integer.parseInt(input.lines().get(0)) >= 5;
            return Optional.of(new Shrinker.Pair(ok("A"), ok(bad ? "B" : "A")));
        };
    }

    @Test
    void theGreedySearchEndsAtTheSmallestFailingValue() {
        InputSchema schema = oneNumber();
        List<TestInput> log = new ArrayList<>();
        Shrinker.ShrinkResult r = new Shrinker(schema, T, T).shrink(TestInput.of("100"), atLeastFive(log));
        assertThat(r.best()).isEqualTo(TestInput.of("5"));
        assertThat(r.budgetExhausted()).isFalse();
        assertThat(r.candidatesAccepted()).isPositive();
        assertThat(r.candidatesTried()).isEqualTo(log.size()).isGreaterThan(r.candidatesAccepted());
        assertThat(r.outcomes()).isPresent();
        assertThat(Shrinker.measure(schema, r.best())).isLessThan(Shrinker.measure(schema, TestInput.of("100")));
    }

    @Test
    void anInputThatCannotShrinkIsReturnedUnchanged() {
        Shrinker.ShrinkResult r = new Shrinker(oneNumber(), T, T).shrink(TestInput.of("5"), atLeastFive(new ArrayList<>()));
        assertThat(r.best()).isEqualTo(TestInput.of("5"));
        assertThat(r.candidatesAccepted()).isZero();
        assertThat(r.outcomes()).isEmpty();
    }

    @Test
    void aZeroBudgetReturnsTheFailingInputAtOnce() {
        List<TestInput> log = new ArrayList<>();
        Shrinker.ShrinkResult r = new Shrinker(oneNumber(), Duration.ZERO, T).shrink(TestInput.of("100"), atLeastFive(log));
        assertThat(r.best()).isEqualTo(TestInput.of("100"));
        assertThat(r.budgetExhausted()).isTrue();
        assertThat(log).isEmpty();
    }

    @Test
    void theBudgetStopsTheSearchWithTheBestSoFar() {
        Shrinker.BothRunner slow = (input, timeout) -> {
            try {
                Thread.sleep(60);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            boolean bad = Integer.parseInt(input.lines().get(0)) >= 5;
            return Optional.of(new Shrinker.Pair(ok("A"), ok(bad ? "B" : "A")));
        };
        Shrinker.ShrinkResult r = new Shrinker(oneNumber(), Duration.ofMillis(150), T).shrink(TestInput.of("999"), slow);
        assertThat(r.budgetExhausted()).isTrue();
        assertThat(Integer.parseInt(r.best().lines().get(0))).isGreaterThanOrEqualTo(5);
    }

    @Test
    void aRunCutByTheBudgetRejectsTheCandidate() {
        Shrinker.BothRunner cut = (input, timeout) -> Optional.empty();
        Shrinker.ShrinkResult r = new Shrinker(oneNumber(), T, T).shrink(TestInput.of("100"), cut);
        assertThat(r.best()).isEqualTo(TestInput.of("100"));
        assertThat(r.candidatesAccepted()).isZero();
        assertThat(r.candidatesTried()).isPositive();
    }

    @Test
    void theTimeoutPassedToARunNeverExceedsTheRemainingBudget() {
        List<Duration> timeouts = new ArrayList<>();
        Shrinker.BothRunner spy = (input, timeout) -> {
            timeouts.add(timeout);
            return Optional.empty();
        };
        new Shrinker(oneNumber(), Duration.ofMillis(800), Duration.ofSeconds(5)).shrink(TestInput.of("100"), spy);
        assertThat(timeouts).isNotEmpty().allMatch(d -> d.compareTo(Duration.ofMillis(800)) <= 0);
    }
}