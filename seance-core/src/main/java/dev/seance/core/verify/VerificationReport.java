package dev.seance.core.verify;

import java.util.List;
import java.util.Optional;

/**
 * The immutable result of one verification. It holds only values derived from the source, the Seed, the runs,
 * the Cobc_Version and the timings. {@code runsMatched + runsMismatched + runsInconclusive == runsExecuted}.
 *
 * @param failures    the first 5 MISMATCH runs, in run order
 * @param diagnostics cobc or javac output (at most 64 KB) when a compiler rejected the program
 * @param runRecords  one record per executed run, in run order ({@code runRecords.size() == runsExecuted});
 *                    empty when no run was executed
 */
public record VerificationReport(Verdict verdict, String message, int runsRequested, int runsExecuted,
                                 int runsMatched, int runsMismatched, int runsInconclusive, long seed,
                                 Optional<String> cobcVersion, Timings timings, List<FailureDetail> failures,
                                 Optional<ShrunkFailure> shrunk, Optional<String> diagnostics,
                                 List<RunRecord> runRecords) {
    public VerificationReport {
        failures = List.copyOf(failures);
        runRecords = List.copyOf(runRecords);
    }

    /** A report without run records. */
    public VerificationReport(Verdict verdict, String message, int runsRequested, int runsExecuted,
                              int runsMatched, int runsMismatched, int runsInconclusive, long seed,
                              Optional<String> cobcVersion, Timings timings, List<FailureDetail> failures,
                              Optional<ShrunkFailure> shrunk, Optional<String> diagnostics) {
        this(verdict, message, runsRequested, runsExecuted, runsMatched, runsMismatched, runsInconclusive, seed,
                cobcVersion, timings, failures, shrunk, diagnostics, List.of());
    }

    /** The same report with zeroed timings (per-run times too), for comparing two verifications of the same input. */
    public VerificationReport withoutTimings() {
        return new VerificationReport(verdict, message, runsRequested, runsExecuted, runsMatched, runsMismatched,
                runsInconclusive, seed, cobcVersion, Timings.ZERO, failures, shrunk, diagnostics,
                runRecords.stream().map(RunRecord::withoutTimings).toList());
    }
}
