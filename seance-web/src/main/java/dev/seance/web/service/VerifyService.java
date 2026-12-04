package dev.seance.web.service;

import dev.seance.core.verify.VerificationReport;
import dev.seance.core.verify.Verifier;
import dev.seance.core.verify.VerifyOptions;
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

    public VerifyService(Verifier verifier) {
        this.verifier = verifier;
    }

    public VerificationReport verify(String source, int runs, OptionalLong seed) {
        LOG.info("verify {} runs={}", SourceLog.describe(source), runs);
        VerifyOptions options = VerifyOptions.defaults().withRuns(runs);
        if (seed.isPresent()) {
            options = options.withSeed(seed.getAsLong());
        }
        return verifier.verify(source, options);
    }
}
