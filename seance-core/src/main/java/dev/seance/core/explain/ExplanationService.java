package dev.seance.core.explain;

/**
 * Produces a plain-English explanation of a translated COBOL program. Provider-agnostic: implementations
 * decide where the text comes from. Implementations never throw for model or network problems; they return
 * {@link ExplanationResult.Unavailable} or {@link ExplanationResult.DailyLimitReached} instead.
 */
public interface ExplanationService {

    ExplanationResult explain(ExplanationRequest request);
}
