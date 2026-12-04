package dev.seance.web.api;

import dev.seance.core.verify.CobcRunner;
import dev.seance.core.verify.CobcStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** {@code GET /api/health}: the app is up, and whether GnuCOBOL is usable. Never compiles anything. */
@RestController
public class HealthController {

    /** The body of {@code GET /api/health}. */
    public record HealthResponse(String status, boolean cobcAvailable, String cobcVersion) {
    }

    private final CobcRunner cobcRunner;

    public HealthController(CobcRunner cobcRunner) {
        this.cobcRunner = cobcRunner;
    }

    @GetMapping("/api/health")
    public HealthResponse health() {
        CobcStatus status = cobcRunner.status();
        return new HealthResponse("UP", status.available(), status.version().orElse(null));
    }
}
