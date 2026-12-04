package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.verify.RunRecord.Outcome;
import java.util.List;
import java.util.OptionalInt;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class RunRecordsTest {

    private static RunOutcome ok(String out) {
        return new RunOutcome(OutcomeKind.COMPLETED, out);
    }

    private static RunRecord addOne(RunOutcome cobol, RunOutcome java) {
        RunRecords records = new RunRecords();
        records.add(0, TestInput.of("1", "AB"), cobol, java, RunComparator.compare(cobol, java), 7, 3);
        return records.list().get(0);
    }

    @Test
    void matchedRunStoresTheOutputOnce() {
        RunRecord r = addOne(ok("X\r\n"), ok("X\n"));
        assertThat(r.index()).isEqualTo(1);
        assertThat(r.inputLines()).containsExactly("1", "AB");
        assertThat(r.outcome()).isEqualTo(Outcome.MATCHED);
        assertThat(r.comparison()).isEqualTo(ComparisonKind.MATCH);
        assertThat(r.detailsOmitted()).isFalse();
        RunRecord.Details d = r.details().orElseThrow();
        assertThat(d.cobolOutput()).isEqualTo("X\n");
        assertThat(d.javaOutput()).isEmpty();
        assertThat(d.truncated()).isFalse();
        assertThat(d.firstDifferenceLine()).isEmpty();
        assertThat(d.cobolMillis()).isEqualTo(7);
        assertThat(d.javaMillis()).isEqualTo(3);
    }

    @Test
    void mismatchedRunStoresBothOutputsAndTheFirstDifference() {
        RunRecord r = addOne(ok("A\nB\n"), ok("A\nC\n"));
        assertThat(r.outcome()).isEqualTo(Outcome.MISMATCHED);
        RunRecord.Details d = r.details().orElseThrow();
        assertThat(d.cobolOutput()).isEqualTo("A\nB\n");
        assertThat(d.javaOutput()).contains("A\nC\n");
        assertThat(d.firstDifferenceLine()).isEqualTo(OptionalInt.of(2));
    }

    @Test
    void outcomesFollowTheComparisonAndTheKinds() {
        RunOutcome timeout = new RunOutcome(OutcomeKind.TIMEOUT, "");
        RunOutcome crashed = new RunOutcome(OutcomeKind.CRASHED, "x\n");
        RunOutcome limit = new RunOutcome(OutcomeKind.OUTPUT_LIMIT, "x\n");
        assertThat(addOne(timeout, timeout).outcome()).isEqualTo(Outcome.TIMEOUT);
        assertThat(addOne(timeout, timeout).comparison()).isEqualTo(ComparisonKind.INCONCLUSIVE);
        assertThat(addOne(ok(""), timeout).outcome()).isEqualTo(Outcome.TIMEOUT);
        assertThat(addOne(ok(""), timeout).comparison()).isEqualTo(ComparisonKind.MISMATCH);
        assertThat(addOne(ok("x\n"), crashed).outcome()).isEqualTo(Outcome.CRASHED);
        assertThat(addOne(crashed, crashed).outcome()).isEqualTo(Outcome.MATCHED);
        assertThat(addOne(limit, limit).outcome()).isEqualTo(Outcome.INCONCLUSIVE);
    }

    @Test
    void outputIsCutToOneHundredLines() {
        String many = "L\n".repeat(150);
        RunRecords.Cut cut = RunRecords.cut(many);
        assertThat(cut.truncated()).isTrue();
        assertThat(cut.text()).isEqualTo("L\n".repeat(100));
        assertThat(RunRecords.cut("L\n".repeat(100))).isEqualTo(new RunRecords.Cut("L\n".repeat(100), false));
        // 100 lines and a last line without \n: the extra text is cut.
        assertThat(RunRecords.cut("L\n".repeat(100) + "tail").truncated()).isTrue();
    }

    @Test
    void outputIsCutToFourKilobytes() {
        String wide = "Y".repeat(5000) + "\n";
        RunRecords.Cut cut = RunRecords.cut(wide);
        assertThat(cut.truncated()).isTrue();
        assertThat(cut.text()).hasSize(4096);
        assertThat(RunRecords.cut("Y".repeat(4096)).truncated()).isFalse();
        RunRecord r = addOne(ok(wide), ok("other\n"));
        assertThat(r.details().orElseThrow().truncated()).isTrue();
        assertThat(r.details().orElseThrow().cobolOutput()).hasSize(4096);
        assertThat(r.details().orElseThrow().javaOutput()).contains("other\n");
    }

    @Test
    void afterAboutOneMegabyteTheRemainingRunsOmitTheirDetails() {
        RunRecords records = new RunRecords();
        RunOutcome cobol = ok("C".repeat(4000));
        RunOutcome java = ok("J".repeat(4000));
        RunComparison comparison = RunComparator.compare(cobol, java);
        for (int i = 0; i < 200; i++) {
            records.add(i, TestInput.of(Integer.toString(i)), cobol, java, comparison, 1, 1);
        }
        List<RunRecord> list = records.list();
        assertThat(list).hasSize(200);
        assertThat(list).extracting(RunRecord::index).containsExactlyElementsOf(
                IntStream.rangeClosed(1, 200).boxed().toList());
        int firstOmitted = (int) list.stream().takeWhile(r -> !r.detailsOmitted()).count();
        assertThat(firstOmitted).isBetween(100, 140);
        assertThat(list.subList(firstOmitted, 200)).allSatisfy(r -> {
            assertThat(r.detailsOmitted()).isTrue();
            assertThat(r.outcome()).isEqualTo(Outcome.MISMATCHED);
            assertThat(r.inputLines()).hasSize(1);
        });
        long kept = list.stream().flatMap(r -> r.details().stream())
                .mapToLong(d -> d.cobolOutput().length() + d.javaOutput().map(String::length).orElse(0)).sum();
        assertThat(kept).isLessThanOrEqualTo(RunRecords.MAX_TOTAL_CHARS);
    }

    @Test
    void smallMatchedRunsNeverReachTheCap() {
        RunRecords records = new RunRecords();
        RunOutcome out = ok("Z".repeat(4000));
        RunComparison comparison = RunComparator.compare(out, out);
        for (int i = 0; i < 200; i++) {
            records.add(i, TestInput.of(), out, out, comparison, 0, 0);
        }
        assertThat(records.list()).noneMatch(RunRecord::detailsOmitted);
    }
}
