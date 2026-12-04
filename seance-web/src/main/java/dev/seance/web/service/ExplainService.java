package dev.seance.web.service;

import dev.seance.core.Seance;
import dev.seance.core.TranslationResult;
import dev.seance.core.explain.Explanation;
import dev.seance.core.explain.ExplanationRequest;
import dev.seance.core.explain.ExplanationResult;
import dev.seance.core.explain.ExplanationService;
import dev.seance.web.api.ExplainResponse;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Explains a program: Sample_Explanation first, then the Explanation_Cache, then one model call shared by
 * identical concurrent requests. Only successful explanations are cached.
 */
@Service
public class ExplainService {

    private static final Logger LOG = LoggerFactory.getLogger(ExplainService.class);

    private final SampleCatalog samples;
    private final ExplanationService service;
    private final ExplanationCache cache;
    private final ConcurrentHashMap<String, CompletableFuture<ExplanationResult>> inFlight =
            new ConcurrentHashMap<>();

    @Autowired
    public ExplainService(SampleCatalog samples, ExplanationService service) {
        this(samples, service, new ExplanationCache(ExplanationCache.DEFAULT_CAPACITY));
    }

    public ExplainService(SampleCatalog samples, ExplanationService service, ExplanationCache cache) {
        this.samples = samples;
        this.service = service;
        this.cache = cache;
    }

    /** @throws dev.seance.core.SeanceException when the source does not translate (no service call) */
    public ExplainResponse explain(String source) {
        LOG.info("explain {}", SourceLog.describe(source));
        TranslationResult translation = Seance.translate(source);
        Optional<Explanation> sample = samples.explanationFor(Hashes.normalizedSha256(source));
        if (sample.isPresent()) {
            return ExplainResponse.ok(sample.get(), "sample");
        }
        String key = Hashes.sha256(source);
        Optional<Explanation> cached = cache.get(key);
        if (cached.isPresent()) {
            return ExplainResponse.ok(cached.get(), "cache");
        }
        ExplanationResult result = singleFlight(key, () -> service.explain(ExplanationRequest.of(source, translation)));
        return switch (result) {
            case ExplanationResult.Explained explained -> ExplainResponse.ok(explained.explanation(), "model");
            case ExplanationResult.DailyLimitReached limit -> ExplainResponse.dailyLimit();
            case ExplanationResult.Unavailable unavailable -> ExplainResponse.unavailable();
        };
    }

    interface Call {
        ExplanationResult run();
    }

    /**
     * Runs {@code call} once for concurrent requests with the same key. The in-flight entry is removed before
     * the waiters are released, so a request arriving afterwards never joins a finished call.
     */
    ExplanationResult singleFlight(String key, Call call) {
        CompletableFuture<ExplanationResult> mine = new CompletableFuture<>();
        CompletableFuture<ExplanationResult> existing = inFlight.putIfAbsent(key, mine);
        if (existing != null) {
            return existing.join();
        }
        ExplanationResult result = new ExplanationResult.Unavailable();
        try {
            result = call.run();
            if (result == null) {
                result = new ExplanationResult.Unavailable();
            }
            if (result instanceof ExplanationResult.Explained explained) {
                cache.put(key, explained.explanation());
            }
        } catch (RuntimeException e) {
            LOG.warn("explanation service failed: {}", e.getClass().getSimpleName());
            result = new ExplanationResult.Unavailable();
        } finally {
            inFlight.remove(key, mine);
            mine.complete(result);
        }
        return result;
    }
}
