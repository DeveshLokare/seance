package dev.seance.core.explain;

import java.util.Objects;

/** The outcome of {@link ExplanationService#explain}. */
public sealed interface ExplanationResult {

    /** Shown when no explanation could be produced. */
    String UNAVAILABLE_TEXT = "Explanation unavailable";
    /** Shown when the daily quota of model requests is spent. */
    String DAILY_LIMIT_TEXT = "Explanation unavailable (daily limit reached)";

    /** An explanation was produced. */
    record Explained(Explanation explanation) implements ExplanationResult {
        public Explained {
            Objects.requireNonNull(explanation, "explanation");
        }
    }

    /** No explanation: no service configured, an error, a timeout, or unusable output. */
    record Unavailable() implements ExplanationResult {
    }

    /** No explanation because the daily quota of model requests is spent. */
    record DailyLimitReached() implements ExplanationResult {
    }
}
