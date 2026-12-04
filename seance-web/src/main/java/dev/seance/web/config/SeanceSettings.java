package dev.seance.web.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/**
 * Operator settings from {@code application.yml}, where each property names its environment variable.
 * Numeric settings are bound as strings and parsed here, so a bad value fails start-up with a message
 * naming the variable.
 *
 * @param runtimeJar         the seance-runtime jar ({@code SEANCE_RUNTIME_JAR}); blank when unset
 * @param rateLimitPerMinute {@code SEANCE_RATE_LIMIT_PER_MINUTE}, 1 to 10,000 (default 10)
 * @param llm                the model settings
 */
@ConfigurationProperties("seance")
public record SeanceSettings(String runtimeJar, String rateLimitPerMinute, LlmSettings llm) {

    public static final String RATE_LIMIT_VARIABLE = "SEANCE_RATE_LIMIT_PER_MINUTE";
    public static final String DAILY_CAP_VARIABLE = "SEANCE_LLM_DAILY_CAP";
    public static final int DEFAULT_RATE_LIMIT = 10;
    public static final int DEFAULT_DAILY_CAP = 40;

    @ConstructorBinding
    public SeanceSettings {
        runtimeJar = runtimeJar == null ? "" : runtimeJar.trim();
        parseRateLimit(rateLimitPerMinute);
        llm = llm == null ? new LlmSettings(null, null, null, null) : llm;
    }

    /** Convenience for tests: no LLM settings. */
    public SeanceSettings(String runtimeJar, String rateLimitPerMinute) {
        this(runtimeJar, rateLimitPerMinute, null);
    }

    /** Requests per minute per client for each of verify and explain. */
    public int rateLimit() {
        return parseRateLimit(rateLimitPerMinute);
    }

    static int parseRateLimit(String value) {
        return parseInt(value, DEFAULT_RATE_LIMIT, 1, 10_000, RATE_LIMIT_VARIABLE);
    }

    /**
     * The model settings. {@code fallbackModels} is null when unset (default fallbacks) and blank when set to
     * nothing (no fallbacks).
     *
     * @param apiKey   {@code SEANCE_LLM_API_KEY}; blank means no model calls
     * @param dailyCap {@code SEANCE_LLM_DAILY_CAP}, 0 to 1,000 (default 40)
     */
    public record LlmSettings(String apiKey, String model, String fallbackModels, String dailyCap) {

        public LlmSettings {
            apiKey = apiKey == null ? "" : apiKey.strip();
            parseInt(dailyCap, DEFAULT_DAILY_CAP, 0, 1_000, DAILY_CAP_VARIABLE);
        }

        public boolean hasKey() {
            return !apiKey.isEmpty();
        }

        public int cap() {
            return parseInt(dailyCap, DEFAULT_DAILY_CAP, 0, 1_000, DAILY_CAP_VARIABLE);
        }

        /** Never prints the key. */
        @Override
        public String toString() {
            return "LlmSettings[apiKey=" + (hasKey() ? "***" : "") + ", model=" + model + ", fallbackModels="
                    + fallbackModels + ", dailyCap=" + dailyCap + "]";
        }
    }

    /** Parses {@code value} as an integer in {@code [min, max]}; null or blank gives {@code defaultValue}. */
    static int parseInt(String value, int defaultValue, int min, int max, String variable) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        String trimmed = value.trim();
        if (trimmed.matches("-?[0-9]{1,9}")) {
            int n = Integer.parseInt(trimmed);
            if (n >= min && n <= max) {
                return n;
            }
        }
        throw new IllegalStateException(variable + " must be an integer from " + min + " to " + max);
    }
}
