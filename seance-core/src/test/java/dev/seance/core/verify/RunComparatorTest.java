package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class RunComparatorTest {

    private static RunOutcome o(OutcomeKind kind, String out) {
        return new RunOutcome(kind, out);
    }

    private static ComparisonKind cmp(OutcomeKind a, String x, OutcomeKind b, String y) {
        return RunComparator.compare(o(a, x), o(b, y)).kind();
    }

    @Test
    void theComparisonTable() {
        assertThat(cmp(OutcomeKind.COMPLETED, "A\n", OutcomeKind.COMPLETED, "A\n")).isEqualTo(ComparisonKind.MATCH);
        assertThat(cmp(OutcomeKind.CRASHED, "A\n", OutcomeKind.CRASHED, "A\n")).isEqualTo(ComparisonKind.MATCH);
        assertThat(cmp(OutcomeKind.TIMEOUT, "A", OutcomeKind.TIMEOUT, "B")).isEqualTo(ComparisonKind.INCONCLUSIVE);
        assertThat(cmp(OutcomeKind.TIMEOUT, "", OutcomeKind.TIMEOUT, "")).isEqualTo(ComparisonKind.INCONCLUSIVE);
        assertThat(cmp(OutcomeKind.OUTPUT_LIMIT, "A", OutcomeKind.OUTPUT_LIMIT, "A"))
                .isEqualTo(ComparisonKind.INCONCLUSIVE);
        assertThat(cmp(OutcomeKind.COMPLETED, "A", OutcomeKind.COMPLETED, "B")).isEqualTo(ComparisonKind.MISMATCH);
        assertThat(cmp(OutcomeKind.CRASHED, "A", OutcomeKind.CRASHED, "B")).isEqualTo(ComparisonKind.MISMATCH);
        assertThat(cmp(OutcomeKind.OUTPUT_LIMIT, "A", OutcomeKind.OUTPUT_LIMIT, "B"))
                .isEqualTo(ComparisonKind.MISMATCH);
    }

    @Test
    void differentKindsAlwaysMismatchEvenWithEqualOutput() {
        for (OutcomeKind a : OutcomeKind.values()) {
            for (OutcomeKind b : OutcomeKind.values()) {
                if (a != b) {
                    assertThat(cmp(a, "same", b, "same")).as(a + " vs " + b).isEqualTo(ComparisonKind.MISMATCH);
                }
            }
        }
    }

    @Test
    void crlfAgainstLfMatchesButALoneCarriageReturnDiffers() {
        assertThat(cmp(OutcomeKind.COMPLETED, "A\r\nB\r\n", OutcomeKind.COMPLETED, "A\nB\n"))
                .isEqualTo(ComparisonKind.MATCH);
        assertThat(cmp(OutcomeKind.COMPLETED, "A\rB\n", OutcomeKind.COMPLETED, "A\nB\n"))
                .isEqualTo(ComparisonKind.MISMATCH);
        assertThat(RunComparator.normalize("a\r\r\nb".getBytes(StandardCharsets.ISO_8859_1)))
                .isEqualTo("a\r\nb".getBytes(StandardCharsets.ISO_8859_1));
    }

    @Test
    void firstDifferenceLine() {
        assertThat(RunComparator.compare(o(OutcomeKind.COMPLETED, "A\nB\n"), o(OutcomeKind.COMPLETED, "A\nB")).firstDifferenceLine())
                .isEqualTo(OptionalInt.of(3));
        assertThat(RunComparator.compare(o(OutcomeKind.COMPLETED, "A\nB\nC"), o(OutcomeKind.COMPLETED, "A\nX\nC")).firstDifferenceLine())
                .isEqualTo(OptionalInt.of(2));
        assertThat(RunComparator.compare(o(OutcomeKind.COMPLETED, "A"), o(OutcomeKind.COMPLETED, "A")).firstDifferenceLine())
                .isEmpty();
        assertThat(RunComparator.compare(o(OutcomeKind.COMPLETED, ""), o(OutcomeKind.COMPLETED, "x")).firstDifferenceLine())
                .isEqualTo(OptionalInt.of(1));
    }
}