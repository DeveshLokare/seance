package dev.seance.web.llm;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The Model_List: the primary model, then the fallbacks, every one a free OpenRouter model. Sent as the
 * {@code models} array, so OpenRouter's fallback can only ever pick a free model.
 */
public record ModelList(List<String> ids) {

    public static final String MODEL_VARIABLE = "SEANCE_LLM_MODEL";
    public static final String FALLBACK_VARIABLE = "SEANCE_LLM_FALLBACK_MODELS";
    public static final String DEFAULT_MODEL = "nvidia/nemotron-3-ultra-550b-a55b:free";
    public static final String DEFAULT_FALLBACKS = "google/gemma-4-31b-it:free";

    private static final Pattern FREE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._~/-]*:free");

    public ModelList {
        ids = List.copyOf(ids);
        if (ids.isEmpty()) {
            throw new IllegalArgumentException("a model list needs at least one model");
        }
        for (String id : ids) {
            if (!isFree(id)) {
                throw new IllegalArgumentException("not a free model: " + escape(id));
            }
        }
    }

    public static boolean isFree(String id) {
        return id != null && FREE_ID.matcher(id).matches();
    }

    /**
     * Parses the two settings. A blank {@code model} gives the default; {@code fallbacks} unset (null) gives the
     * default, set but blank gives none. Entries are split on commas and trimmed; empty entries and duplicates
     * are dropped, keeping the first.
     *
     * @throws IllegalStateException naming the variable and the rejected ID when an entry is not a free model
     */
    public static ModelList parse(String model, String fallbacks) {
        Set<String> out = new LinkedHashSet<>();
        String primary = model == null || model.isBlank() ? DEFAULT_MODEL : model.strip();
        check(primary, MODEL_VARIABLE);
        out.add(primary);
        String rest = fallbacks == null ? DEFAULT_FALLBACKS : fallbacks;
        for (String part : rest.split(",", -1)) {
            String id = part.strip();
            if (id.isEmpty()) {
                continue;
            }
            check(id, FALLBACK_VARIABLE);
            out.add(id);
        }
        return new ModelList(new ArrayList<>(out));
    }

    private static void check(String id, String variable) {
        if (!isFree(id)) {
            throw new IllegalStateException(variable + ": model '" + escape(id)
                    + "' is not a free model (IDs must end with :free)");
        }
    }

    /** The ID with control characters shown as {@code \\uXXXX}, cut to 100 characters, for log messages. */
    static String escape(String id) {
        StringBuilder sb = new StringBuilder();
        String shown = id.length() > 100 ? id.substring(0, 100) + "..." : id;
        for (int i = 0; i < shown.length(); i++) {
            char c = shown.charAt(i);
            if (Character.isISOControl(c) || Character.isSurrogate(c) || c == '\u2028' || c == '\u2029') {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
