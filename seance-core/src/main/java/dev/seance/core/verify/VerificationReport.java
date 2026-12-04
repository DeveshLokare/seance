package dev.seance.core.verify;

import java.util.List;
import java.util.Optional;

/**
 * The immutable result of one verification. It holds only values derived from the source, the Seed, the runs,
 * the Cobc_Version and the timings. {@code runsMatched + runsMismatched + runsInconclusive == runsExecuted}.
 *
 * @param failures    the first 5 MISMATCH runs, in run order
 * @param diagnostics cobc or javac output (at most 64 KB) when a compiler rejected the program
 */
public record VerificationReport(Verdict verdict, String message, int runsRequested, int runsExecuted,
                                 int runsMatched, int runsMismatched, int runsInconclusive, long seed,
                                 Optional<String> cobcVersion, Timings timings, List<FailureDetail> failures,
                                 Optional<ShrunkFailure> shrunk, Optional<String> diagnostics) {

    public VerificationReport {
        failures = List.copyOf(failures);
    }

    /** The same report with zeroed timings, for comparing two verifications of the same input. */
    public VerificationReport withoutTimings() {
        return new VerificationReport(verdict, message, runsRequested, runsExecuted, runsMatched, runsMismatched,
                runsInconclusive, seed, cobcVersion, Timings.ZERO, failures, shrunk, diagnostics);
    }
}