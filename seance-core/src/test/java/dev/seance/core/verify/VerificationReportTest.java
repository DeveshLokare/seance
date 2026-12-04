package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class VerificationReportTest {

    private static FailureDetail detail() {
        return new FailureDetail(1, List.of("1"), "a", "b", OutcomeKind.COMPLETED, OutcomeKind.COMPLETED,
                OptionalInt.of(1));
    }

    @Test
    void listsAreCopiedSoTheReportIsImmutable() {
        List<FailureDetail> source = new ArrayList<>(List.of(detail()));
        VerificationReport r = new VerificationReport(Verdict.FAILED, "m", 10, 10, 9, 1, 0, 5L, Optional.empty(),
                new Timings(1, 2, 3, 4, 5, 6), source, Optional.empty(), Optional.empty());
        source.clear();
        assertThat(r.failures()).hasSize(1);
        assertThatThrownBy(() -> r.failures().add(detail())).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void failureInputIsCopiedToo() {
        List<String> input = new ArrayList<>(List.of("x"));
        FailureDetail d = new FailureDetail(1, input, "", "", OutcomeKind.COMPLETED, OutcomeKind.CRASHED,
                OptionalInt.empty());
        input.add("y");
        assertThat(d.input()).containsExactly("x");
    }

    @Test
    void withoutTimingsZeroesOnlyTheTimings() {
        VerificationReport r = new VerificationReport(Verdict.PASSED, "ok", 3, 3, 3, 0, 0, 9L, Optional.of("v"),
                new Timings(1, 2, 3, 4, 5, 6), List.of(), Optional.empty(), Optional.empty());
        VerificationReport z = r.withoutTimings();
        assertThat(z.timings()).isEqualTo(Timings.ZERO);
        assertThat(z).usingRecursiveComparison().ignoringFields("timings").isEqualTo(r);
        assertThat(z.withoutTimings()).isEqualTo(z);
    }
}