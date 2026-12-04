package dev.seance.web.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.verify.FailureDetail;
import dev.seance.core.verify.OutcomeKind;
import dev.seance.core.verify.ShrunkFailure;
import dev.seance.core.verify.Timings;
import dev.seance.core.verify.Verdict;
import dev.seance.core.verify.VerificationReport;
import dev.seance.web.api.VerifyResponse;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReportMapperTest {

    private static VerificationReport unavailable(String message, Optional<String> version) {
        return new VerificationReport(Verdict.UNAVAILABLE, message, 100, 0, 0, 0, 0, 7L, version, Timings.ZERO,
                List.of(), Optional.empty(), Optional.empty());
    }

    @Test
    void missingCobcGetsTheFixedCobcText() {
        VerifyResponse r = new ReportMapper().map(unavailable("GnuCOBOL not available: cobc could not be started: "
                + "/usr/bin/cobc: Permission denied", Optional.empty()));
        assertThat(r.message()).isEqualTo("GnuCOBOL is not available on this server, so verification cannot run.");
        assertThat(r.passed()).isFalse();
        assertThat(r.cobcVersion()).isNull();
    }

    @Test
    void missingRuntimeGetsTheFixedRuntimeText() {
        VerifyResponse r = new ReportMapper().map(unavailable(
                "Runtime not found: SEANCE_RUNTIME_JAR points to /opt/seance/x.jar, which does not exist",
                Optional.of("cobc (GnuCOBOL) 3.2.0")));
        assertThat(r.message())
                .isEqualTo("The S\u00e9ance runtime is not available on this server, so verification cannot run.");
        assertThat(r.cobcVersion()).isEqualTo("cobc (GnuCOBOL) 3.2.0");
    }

    @Test
    void otherUnavailableMessagesAreReplacedToo() {
        VerifyResponse r = new ReportMapper().map(unavailable("The Java compiler crashed.",
                Optional.of("cobc (GnuCOBOL) 3.2.0")));
        assertThat(r.message()).isEqualTo(ReportMapper.OTHER_UNAVAILABLE);
    }

    @Test
    void failuresShrunkAndNullFirstDifferenceLine(@TempDir Path work) {
        FailureDetail kindOnly = new FailureDetail(2, List.of("A"), "", "", OutcomeKind.TIMEOUT,
                OutcomeKind.COMPLETED, OptionalInt.empty());
        String diagnostics = work.toAbsolutePath() + "/seance-java-1/Prog.java:3: error\n"
                + work.toAbsolutePath().toString().replace('\\', '/') + "/x";
        VerificationReport report = new VerificationReport(Verdict.FAILED, "First difference: run 2", 10, 10, 9, 1,
                0, Long.MAX_VALUE, Optional.of("v"), new Timings(1, 2, 3, 4, 5, 6), List.of(kindOnly),
                Optional.of(new ShrunkFailure(kindOnly, 12, 3, false)), Optional.of(diagnostics));
        VerifyResponse r = new ReportMapper(new Redactor(work)).map(report);
        assertThat(r.seed()).isEqualTo("9223372036854775807");
        assertThat(r.failures()).singleElement().satisfies(f -> {
            assertThat(f.firstDifferenceLine()).isNull();
            assertThat(f.expectedKind()).isEqualTo("TIMEOUT");
        });
        assertThat(r.shrunk().firstDifferenceLine()).isNull();
        assertThat(r.shrunk().candidatesTried()).isEqualTo(12);
        assertThat(r.shrunk().candidatesAccepted()).isEqualTo(3);
        assertThat(r.shrunk().budgetExhausted()).isFalse();
        assertThat(r.diagnostics()).isEqualTo("<work>/seance-java-1/Prog.java:3: error\n<work>/x")
                .doesNotContain(work.toString());
    }
}
