package dev.seance.core.explain;

/** The service used when no model is configured: always "Explanation unavailable". */
public final class NoOpExplanationService implements ExplanationService {

    @Override
    public ExplanationResult explain(ExplanationRequest request) {
        return new ExplanationResult.Unavailable();
    }
}
