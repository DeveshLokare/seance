package dev.seance.web.llm;

import dev.seance.core.explain.Explanation;
import dev.seance.core.explain.ExplanationRequest;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** The Explanation_Limits: field sizes every Explanation returned by the Web_App satisfies. */
public final class ExplanationLimits {

    public static final int SUMMARY = 2_000;
    public static final int PARAGRAPHS = 100;
    public static final int PARAGRAPH_NAME = 64;
    public static final int PARAGRAPH_TEXT = 1_000;
    public static final int SUGGESTIONS = 200;
    public static final int SUGGESTION_KEY = 64;
    public static final int SUGGESTION_VALUE = 64;

    private ExplanationLimits() {
    }

    /**
     * Trims {@code text} and cuts it to at most {@code max} chars without splitting a surrogate pair. Unpaired
     * surrogates (possible through JSON escapes) become U+FFFD, so the text can always be encoded.
     */
    public static String truncate(String text, int max) {
        String t = withoutLoneSurrogates(text).strip();
        if (t.length() <= max) {
            return t;
        }
        int end = max;
        if (end > 0 && Character.isHighSurrogate(t.charAt(end - 1)) && Character.isLowSurrogate(t.charAt(end))) {
            end--;
        }
        return t.substring(0, end).strip();
    }

    static String withoutLoneSurrogates(String text) {
        StringBuilder sb = null;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean pairStart = Character.isHighSurrogate(c) && i + 1 < text.length()
                    && Character.isLowSurrogate(text.charAt(i + 1));
            if (pairStart) {
                if (sb != null) {
                    sb.append(c).append(text.charAt(i + 1));
                }
                i++;
                continue;
            }
            if (Character.isSurrogate(c)) {
                if (sb == null) {
                    sb = new StringBuilder(text.length()).append(text, 0, i);
                }
                sb.append('\uFFFD');
            } else if (sb != null) {
                sb.append(c);
            }
        }
        return sb == null ? text : sb.toString();
    }

    static boolean hasLoneSurrogate(String text) {
        return !withoutLoneSurrogates(text).equals(text);
    }

    /** Whether every field is within its limit, the summary is not blank, and no text has a lone surrogate. */
    public static boolean satisfies(Explanation e) {
        if (e.summary().isBlank() || e.summary().length() > SUMMARY || hasLoneSurrogate(e.summary())) {
            return false;
        }
        if (e.paragraphs().size() > PARAGRAPHS || e.nameSuggestions().size() > SUGGESTIONS) {
            return false;
        }
        for (Explanation.Paragraph p : e.paragraphs()) {
            if (p.name().isEmpty() || p.name().length() > PARAGRAPH_NAME || p.explanation().length() > PARAGRAPH_TEXT
                    || hasLoneSurrogate(p.name()) || hasLoneSurrogate(p.explanation())) {
                return false;
            }
        }
        for (Map.Entry<String, String> s : e.nameSuggestions().entrySet()) {
            if (s.getKey().isEmpty() || s.getKey().length() > SUGGESTION_KEY || s.getValue().isBlank()
                    || s.getValue().length() > SUGGESTION_VALUE || hasLoneSurrogate(s.getValue())) {
                return false;
            }
        }
        return true;
    }

    /** Whether every paragraph name and suggestion key exists in the program, in the program's spelling. */
    public static boolean groundedIn(Explanation e, ExplanationRequest request) {
        Set<String> paragraphs = Set.copyOf(request.paragraphNames());
        boolean paragraphsOk = e.paragraphs().stream().allMatch(p -> paragraphs.contains(p.name()));
        boolean distinct = e.paragraphs().stream().map(p -> p.name().toUpperCase(Locale.ROOT))
                .collect(Collectors.toSet()).size() == e.paragraphs().size();
        return paragraphsOk && distinct && request.nameMap().keySet().containsAll(e.nameSuggestions().keySet());
    }
}
