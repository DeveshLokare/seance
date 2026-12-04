package dev.seance.web.service;

import dev.seance.core.verify.FailureDetail;
import dev.seance.core.verify.RunRecord;
import dev.seance.core.verify.ShrunkFailure;
import dev.seance.core.verify.Verdict;
import dev.seance.core.verify.VerificationReport;
import dev.seance.web.api.VerifyResponse;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Converts a {@link VerificationReport} into the API's {@link VerifyResponse}. */
@Component
public class ReportMapper {

    public static final String COBC_UNAVAILABLE =
            "GnuCOBOL is not available on this server, so verification cannot run.";
    public static final String RUNTIME_UNAVAILABLE =
            "The S\u00e9ance runtime is not available on this server, so verification cannot run.";
    public static final String OTHER_UNAVAILABLE =
            "Verification cannot run on this server right now. Please try again later.";

    private static final Logger LOG = LoggerFactory.getLogger(ReportMapper.class);

    private final Redactor redactor;

    public ReportMapper() {
        this(Redactor.forTempDir());
    }

    public ReportMapper(Redactor redactor) {
        this.redactor = redactor;
    }

    public VerifyResponse map(VerificationReport report) {
        String message = report.message();
        if (report.verdict() == Verdict.UNAVAILABLE) {
            LOG.warn("verification unavailable: {}", report.message());
            message = publicUnavailableText(report);
        } else {
            message = redactor.redact(message);
        }
        var t = report.timings();
        return new VerifyResponse(report.verdict() == Verdict.PASSED, report.verdict().name(), message,
                report.runsRequested(), report.runsExecuted(), report.runsMatched(), report.runsMismatched(),
                report.runsInconclusive(), Long.toString(report.seed()), report.cobcVersion().orElse(null),
                new VerifyResponse.Timings(t.cobcCompileMillis(), t.javaCompileMillis(), t.cobolRunsMillis(),
                        t.javaRunsMillis(), t.shrinkMillis(), t.totalMillis()),
                report.failures().stream().map(ReportMapper::failure).toList(),
                report.shrunk().map(ReportMapper::shrunk).orElse(null),
                report.diagnostics().map(redactor::redact).orElse(null),
                report.runRecords().stream().map(ReportMapper::runRecord).toList());
    }

    static VerifyResponse.RunRecord runRecord(RunRecord r) {
        if (r.details().isEmpty()) {
            return new VerifyResponse.RunRecord(r.index(), List.copyOf(r.inputLines()), r.outcome().name(),
                    r.comparison().name(), true, null, null, null, null, null, null, null, null);
        }
        RunRecord.Details d = r.details().get();
        return new VerifyResponse.RunRecord(r.index(), List.copyOf(r.inputLines()), r.outcome().name(),
                r.comparison().name(), false, d.cobolKind().name(), d.javaKind().name(), d.cobolOutput(),
                d.javaOutput().orElse(null), d.truncated(),
                d.firstDifferenceLine().isPresent() ? d.firstDifferenceLine().getAsInt() : null, d.cobolMillis(),
                d.javaMillis());
    }

    private static String publicUnavailableText(VerificationReport report) {
        String original = report.message() == null ? "" : report.message();
        if (report.cobcVersion().isEmpty() || original.startsWith("GnuCOBOL not available")) {
            return COBC_UNAVAILABLE;
        }
        if (original.startsWith("Runtime not found")) {
            return RUNTIME_UNAVAILABLE;
        }
        return OTHER_UNAVAILABLE;
    }

    static VerifyResponse.Failure failure(FailureDetail d) {
        return new VerifyResponse.Failure(d.run(), List.copyOf(d.input()), d.expected(), d.actual(),
                d.expectedKind().name(), d.actualKind().name(),
                d.firstDifferenceLine().isPresent() ? d.firstDifferenceLine().getAsInt() : null);
    }

    static VerifyResponse.Shrunk shrunk(ShrunkFailure s) {
        FailureDetail d = s.detail();
        return new VerifyResponse.Shrunk(d.run(), List.copyOf(d.input()), d.expected(), d.actual(),
                d.expectedKind().name(), d.actualKind().name(),
                d.firstDifferenceLine().isPresent() ? d.firstDifferenceLine().getAsInt() : null,
                s.candidatesTried(), s.candidatesAccepted(), s.budgetExhausted());
    }
}
