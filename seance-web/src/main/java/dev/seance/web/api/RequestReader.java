package dev.seance.web.api;

import com.fasterxml.jackson.databind.JsonNode;
import dev.seance.core.verify.VerifyOptions;
import java.util.List;
import java.util.OptionalLong;
import java.util.regex.Pattern;

/**
 * Reads the fields of a request body bound as a {@link JsonNode}. Binding to {@code JsonNode} instead of a
 * record avoids Jackson's scalar coercions, so a number for {@code source} or {@code 1.5} for {@code runs}
 * is rejected instead of converted. Unknown fields are ignored.
 */
public final class RequestReader {

    public static final String RUNS_MESSAGE = "\"runs\" must be an integer from 1 to " + VerifyOptions.MAX_RUNS;
    public static final String SEED_MESSAGE = "\"seed\" must be a decimal string of a signed 64-bit integer "
            + "(-9223372036854775808 to 9223372036854775807)";

    private static final Pattern SEED = Pattern.compile("-?[0-9]{1,19}");

    private RequestReader() {
    }

    /** The {@code source} string; the body must be a JSON object. */
    public static String source(JsonNode body) {
        if (body == null || !body.isObject() || !body.path("source").isTextual()) {
            throw new BadRequestException(ErrorResponses.BAD_BODY);
        }
        return body.get("source").textValue();
    }

    /**
     * Rejects the first field of {@code body} that is not in {@code allowed}, whatever its value (even null).
     * Used by {@code /api/haunt}, which must never accept Java from the client; the other endpoints ignore
     * unknown fields.
     */
    public static void rejectUnknownFields(JsonNode body, java.util.SequencedSet<String> allowed, String endpoint) {
        if (body == null || !body.isObject()) {
            throw new BadRequestException(ErrorResponses.BAD_BODY);
        }
        java.util.Iterator<String> names = body.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if (!allowed.contains(name)) {
                List<String> quoted = allowed.stream().map(a -> "\"" + a + "\"").toList();
                String list = String.join(", ", quoted.subList(0, quoted.size() - 1)) + " and "
                        + quoted.get(quoted.size() - 1);
                throw new BadRequestException("Unknown field \"" + shown(name) + "\"; " + endpoint
                        + " accepts only " + list);
            }
        }
    }

    /** A field name as shown in a message: at most 64 characters, control characters escaped. */
    static String shown(String name) {
        String cut = name.length() > 64 ? name.substring(0, 64) + "..." : name;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cut.length(); i++) {
            char c = cut.charAt(i);
            if (Character.isISOControl(c) || Character.isSurrogate(c) || c == '"' || c == '\\') {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** {@code runs}: absent gives {@link VerifyOptions#DEFAULT_RUNS}; otherwise an integer from 1 to 200. */
    public static int runs(JsonNode body) {
        JsonNode runs = body.get("runs");
        if (runs == null) {
            return VerifyOptions.DEFAULT_RUNS;
        }
        if (!runs.isIntegralNumber() || !runs.canConvertToInt()) {
            throw new BadRequestException(RUNS_MESSAGE);
        }
        int n = runs.intValue();
        if (n < 1 || n > VerifyOptions.MAX_RUNS) {
            throw new BadRequestException(RUNS_MESSAGE);
        }
        return n;
    }

    /** {@code seed}: absent gives none; otherwise a JSON string holding a signed 64-bit decimal integer. */
    public static OptionalLong seed(JsonNode body) {
        JsonNode seed = body.get("seed");
        if (seed == null) {
            return OptionalLong.empty();
        }
        if (!seed.isTextual() || !SEED.matcher(seed.textValue()).matches()) {
            throw new BadRequestException(SEED_MESSAGE);
        }
        try {
            return OptionalLong.of(Long.parseLong(seed.textValue()));
        } catch (NumberFormatException e) {
            throw new BadRequestException(SEED_MESSAGE);
        }
    }
}
