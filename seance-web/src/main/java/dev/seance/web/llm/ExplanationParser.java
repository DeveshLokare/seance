package dev.seance.web.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.seance.core.explain.Explanation;
import dev.seance.core.explain.ExplanationRequest;
import dev.seance.core.explain.ExplanationResult;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the text of a model response into a bounded {@link Explanation}, or "unavailable". Model output is
 * untrusted: it is only parsed, never executed, and every field is filtered to the program and truncated.
 * Never throws.
 */
public final class ExplanationParser {

    static final int MAX_START_POINTS = 20;

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern THINK_BLOCK = Pattern.compile("(?is)<think>.*?</think>");
    private static final Pattern THINK_CLOSE = Pattern.compile("(?i)</think>");

    public ExplanationResult parse(String content, ExplanationRequest request) {
        try {
            if (content == null) {
                return new ExplanationResult.Unavailable();
            }
            JsonNode object = firstObject(withoutFences(withoutThinking(content)));
            if (object == null) {
                return new ExplanationResult.Unavailable();
            }
            JsonNode summary = object.get("summary");
            if (summary == null || !summary.isTextual() || summary.textValue().isBlank()) {
                return new ExplanationResult.Unavailable();
            }
            Explanation explanation = new Explanation(
                    ExplanationLimits.truncate(summary.textValue(), ExplanationLimits.SUMMARY),
                    paragraphs(object.get("paragraphs"), request),
                    suggestions(object.get("nameSuggestions"), request));
            return new ExplanationResult.Explained(explanation);
        } catch (RuntimeException | StackOverflowError e) {
            return new ExplanationResult.Unavailable();
        }
    }

    /** Removes {@code <think>…</think>} blocks, and everything up to an unmatched {@code </think>}. */
    static String withoutThinking(String text) {
        String out = THINK_BLOCK.matcher(text).replaceAll("");
        Matcher close = THINK_CLOSE.matcher(out);
        int end = -1;
        while (close.find()) {
            end = close.end();
        }
        return end >= 0 ? out.substring(end) : out;
    }

    /** Drops every line whose trimmed text starts with three backticks. */
    static String withoutFences(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (String line : text.split("\n", -1)) {
            if (!line.strip().startsWith("```")) {
                sb.append(line).append('\n');
            }
        }
        return sb.toString();
    }

    /** The first complete JSON object, trying at most {@link #MAX_START_POINTS} opening braces. */
    static JsonNode firstObject(String text) {
        int from = 0;
        for (int tries = 0; tries < MAX_START_POINTS; tries++) {
            int start = text.indexOf('{', from);
            if (start < 0) {
                return null;
            }
            int end = matchingBrace(text, start);
            if (end < 0) {
                from = start + 1; // unbalanced (for example prose with a stray brace): try the next one
                continue;
            }
            try {
                JsonNode node = JSON.readTree(text.substring(start, end + 1));
                if (node != null && node.isObject()) {
                    return node;
                }
            } catch (Exception e) {
                // Not JSON: try the next opening brace.
            }
            from = start + 1;
        }
        return null;
    }

    /** The index of the brace closing the one at {@code start}, honouring strings and escapes; -1 if none. */
    static int matchingBrace(String text, int start) {
        int depth = 0;
        boolean inString = false;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
            } else if (c == '"') {
                inString = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static List<Explanation.Paragraph> paragraphs(JsonNode node, ExplanationRequest request) {
        List<Explanation.Paragraph> out = new ArrayList<>();
        if (node == null || !node.isArray()) {
            return out;
        }
        Map<String, String> byUpper = new HashMap<>();
        for (String name : request.paragraphNames()) {
            byUpper.putIfAbsent(name.toUpperCase(Locale.ROOT), name);
        }
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (JsonNode entry : node) {
            if (out.size() >= ExplanationLimits.PARAGRAPHS) {
                break;
            }
            if (!entry.isObject() || !entry.path("name").isTextual() || !entry.path("explanation").isTextual()) {
                continue;
            }
            String name = byUpper.get(entry.get("name").textValue().strip().toUpperCase(Locale.ROOT));
            String text = ExplanationLimits.truncate(entry.get("explanation").textValue(),
                    ExplanationLimits.PARAGRAPH_TEXT);
            if (name == null || text.isEmpty() || name.length() > ExplanationLimits.PARAGRAPH_NAME
                    || !seen.add(name)) {
                continue;
            }
            out.add(new Explanation.Paragraph(name, text));
        }
        return out;
    }

    private static LinkedHashMap<String, String> suggestions(JsonNode node, ExplanationRequest request) {
        LinkedHashMap<String, String> out = new LinkedHashMap<>();
        if (node == null || !node.isObject()) {
            return out;
        }
        Map<String, String> byUpper = new HashMap<>();
        for (String key : request.nameMap().keySet()) {
            byUpper.putIfAbsent(key.toUpperCase(Locale.ROOT), key);
        }
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext() && out.size() < ExplanationLimits.SUGGESTIONS) {
            Map.Entry<String, JsonNode> field = fields.next();
            String key = byUpper.get(field.getKey().strip().toUpperCase(Locale.ROOT));
            if (key == null || key.length() > ExplanationLimits.SUGGESTION_KEY || out.containsKey(key)
                    || !field.getValue().isTextual() || field.getValue().textValue().isBlank()) {
                continue;
            }
            String value = ExplanationLimits.truncate(field.getValue().textValue(), ExplanationLimits.SUGGESTION_VALUE);
            if (!value.isEmpty()) {
                out.put(key, value);
            }
        }
        return out;
    }
}
