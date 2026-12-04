package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.CobcAvailability;
import dev.seance.core.TieredTries;
import dev.seance.core.ast.Program;
import dev.seance.core.gen.ProgramArbitraries;
import dev.seance.core.parser.FrontEnd;
import dev.seance.core.print.CobolPrinter;
import dev.seance.core.semantic.Validator;
import java.util.List;
import java.util.concurrent.Semaphore;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tag;

/** The run records of a real verification agree with its summary and with the generated inputs. */
@Tag("cobc")
@Tag("slow")
class RunRecordProperties {

    private static final int RUNS = 10;

    @Property
    @TieredTries(5)
    void runRecordsAreConsistentWithTheSummary(@ForAll("programs") Program generated, @ForAll long seed) {
        CobcAvailability.assumeCobc();
        String source = new CobolPrinter().print(generated);
        Verifier verifier = new Verifier(VerifySupport.runtimeEntry(), Verifier.defaultCobc(), new Semaphore(2),
                new ProcessLauncher(), ctx -> { });
        VerificationReport report = verifier.verify(source,
                VerifySupport.propertyOptions().withRuns(RUNS).withSeed(seed));

        List<RunRecord> records = report.runRecords();
        assertThat(records).as(report.message()).hasSize(report.runsExecuted());
        if (report.verdict() == Verdict.PASSED) {
            assertThat(records).hasSize(report.runsRequested());
        }
        assertThat(count(records, RunRecord.Outcome.MATCHED)).isEqualTo(report.runsMatched());
        assertThat(records.stream().filter(r -> r.comparison() == ComparisonKind.MISMATCH).count())
                .isEqualTo(report.runsMismatched());
        assertThat(records.stream().filter(r -> r.comparison() == ComparisonKind.INCONCLUSIVE).count())
                .isEqualTo(report.runsInconclusive());

        InputGenerator inputs = new InputGenerator();
        Program program = new Validator().validate(new FrontEnd().parse(source));
        List<TestInput> expected = inputs.generateAll(inputs.schema(program), seed, RUNS);
        for (int k = 0; k < records.size(); k++) {
            RunRecord record = records.get(k);
            assertThat(record.index()).isEqualTo(k + 1);
            assertThat(record.inputLines()).isEqualTo(expected.get(k).lines());
            assertThat(record.detailsOmitted()).isFalse();
            if (record.outcome() == RunRecord.Outcome.MATCHED) {
                assertThat(record.details().orElseThrow().javaOutput()).isEmpty();
            }
        }
    }

    @Provide
    Arbitrary<Program> programs() {
        return ProgramArbitraries.arbitraryProgram();
    }

    private static long count(List<RunRecord> records, RunRecord.Outcome outcome) {
        return records.stream().filter(r -> r.outcome() == outcome).count();
    }
}
