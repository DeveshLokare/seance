package dev.seance.web.api;

import com.fasterxml.jackson.databind.JsonNode;
import dev.seance.core.verify.Verdict;
import dev.seance.core.verify.VerificationReport;
import dev.seance.web.service.ReportMapper;
import dev.seance.web.service.SourceGuard;
import dev.seance.web.service.VerifyService;
import java.util.OptionalLong;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** {@code POST /api/verify}: runs the original through GnuCOBOL and the Java on the same inputs. */
@RestController
public class VerifyController {

    private final VerifyService service;
    private final ReportMapper mapper;

    public VerifyController(VerifyService service, ReportMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @PostMapping(path = "/api/verify", consumes = MediaType.APPLICATION_JSON_VALUE)
    public VerifyResponse verify(@RequestBody JsonNode body) {
        String source = RequestReader.source(body);
        SourceGuard.check(source);
        int runs = RequestReader.runs(body);
        OptionalLong seed = RequestReader.seed(body);
        VerificationReport report = service.verify(source, runs, seed);
        if (report.verdict() == Verdict.BUSY) {
            throw new BusyException();
        }
        return mapper.map(report);
    }
}
