package dev.seance.web.service;

import dev.seance.core.verify.VerificationReport;
import dev.seance.core.verify.Verifier;
import dev.seance.core.verify.VerifyOptions;
import dev.seance.web.config.SeanceSettings;
import java.time.Duration;
import java.util.OptionalLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Calls the Verifier. It adds no logic of its own: validation before cobc rests on {@link Verifier#verify},
 * which translates before it touches cobc.
 */
@Service
public class VerifyService {

    private static final Logger LOG = LoggerFactory.getLogger(VerifyService.class);

    private final Verifier verifier;
    private final Duration compileTimeout;

    public VerifyService(Verifier verifier, SeanceSettings settings) {
        this.verifier = verifier;
        this.compileTimeout = settings.compileTimeoutDuration();
    }

    public VerificationReport verify(String source, int runs, OptionalLong seed) {
        LOG.info("verify {} runs={}", SourceLog.describe(source), runs);
        // The per-run timeout stays at the 5 s default; only the compile timeout is configurable.
        VerifyOptions options = VerifyOptions.defaults().withRuns(runs).withCompileTimeout(compileTimeout);
        if (seed.isPresent()) {
            options = options.withSeed(seed.getAsLong());
        }
        return verifier.verify(source, options);
    }
}
