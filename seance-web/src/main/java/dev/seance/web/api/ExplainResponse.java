package dev.seance.web.api;

import dev.seance.core.explain.Explanation;
import dev.seance.core.explain.ExplanationResult;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The body of {@code POST /api/explain}. {@code status} is OK, UNAVAILABLE or DAILY_LIMIT; {@code origin} is
 * sample, cache, model or none.
 */
public record ExplainResponse(String status, String message, String origin, String summary,
                              List<ParagraphText> paragraphs, Map<String, String> nameSuggestions) {

    /** One paragraph explanation. */
    public record ParagraphText(String name, String explanation) {
    }

    public static ExplainResponse ok(Explanation e, String origin) {
        return new ExplainResponse("OK", "", origin, e.summary(),
                e.paragraphs().stream().map(p -> new ParagraphText(p.name(), p.explanation())).toList(),
                new LinkedHashMap<>(e.nameSuggestions()));
    }

    public static ExplainResponse unavailable() {
        return new ExplainResponse("UNAVAILABLE", ExplanationResult.UNAVAILABLE_TEXT, "none", "", List.of(), Map.of());
    }

    public static ExplainResponse dailyLimit() {
        return new ExplainResponse("DAILY_LIMIT", ExplanationResult.DAILY_LIMIT_TEXT, "none", "", List.of(), Map.of());
    }
}
