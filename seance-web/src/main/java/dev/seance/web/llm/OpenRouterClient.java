package dev.seance.web.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.seance.core.explain.ExplanationRequest;
import dev.seance.core.explain.ExplanationResult;
import dev.seance.core.explain.ExplanationService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Explains programs with free models through OpenRouter's chat completions API. One call sends at most one
 * HTTP request; fallbacks happen inside OpenRouter through the {@code models} array. Never throws.
 */
public final class OpenRouterClient implements ExplanationService {

    /** The only endpoint used in production (Requirement 11.5); not configurable. */
    public static final URI ENDPOINT = URI.create("https://openrouter.ai/api/v1/chat/completions");
    static final int MAX_RESPONSE_BYTES = 262_144;
    static final Duration RESPONSE_TIMEOUT = Duration.ofSeconds(30);
    static final int MAX_IN_FLIGHT = 4;

    private static final Logger LOG = LoggerFactory.getLogger(OpenRouterClient.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpClient http;
    private final URI endpoint;
    private final String apiKey;
    private final ModelList models;
    private final DailyCap cap;
    private final ExplanationParser parser;
    private final Duration timeout;
    private final PromptBuilder prompts = new PromptBuilder();
    private final Semaphore inFlight = new Semaphore(MAX_IN_FLIGHT);

    public OpenRouterClient(HttpClient http, URI endpoint, String apiKey, ModelList models, DailyCap cap,
                            ExplanationParser parser) {
        this(http, endpoint, apiKey, models, cap, parser, RESPONSE_TIMEOUT);
    }

    /** For tests: a shorter response timeout. */
    OpenRouterClient(HttpClient http, URI endpoint, String apiKey, ModelList models, DailyCap cap,
                     ExplanationParser parser, Duration timeout) {
        this.http = http;
        this.endpoint = endpoint;
        this.apiKey = apiKey;
        this.models = models;
        this.cap = cap;
        this.parser = parser;
        this.timeout = timeout;
    }

    @Override
    public ExplanationResult explain(ExplanationRequest request) {
        PromptBuilder.Prompt prompt = prompts.build(request);
        if (prompt.totalChars() > PromptBuilder.MAX_TOTAL_CHARS) {
            LOG.info("explanation skipped: prompt of {} characters is over the limit", prompt.totalChars());
            return new ExplanationResult.Unavailable();
        }
        if (!inFlight.tryAcquire()) {
            LOG.info("explanation skipped: {} model calls already in flight", MAX_IN_FLIGHT);
            return new ExplanationResult.Unavailable();
        }
        CompletableFuture<HttpResponse<byte[]>> future = null;
        try {
            if (!cap.tryAcquire()) {
                LOG.info("explanation skipped: daily cap of {} requests reached", cap.cap());
                return new ExplanationResult.DailyLimitReached();
            }
            HttpRequest httpRequest = HttpRequest.newBuilder(endpoint)
                    .timeout(timeout)
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body(prompt)))
                    .build();
            future = http.sendAsync(httpRequest, new CappedBodyHandler(MAX_RESPONSE_BYTES));
            HttpResponse<byte[]> response = future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            int status = response.statusCode();
            if (status == 429) {
                LOG.warn("model request rate-limited by OpenRouter (HTTP 429)");
                return new ExplanationResult.DailyLimitReached();
            }
            if (status != 200) {
                LOG.warn("model request failed with HTTP {}", status);
                return new ExplanationResult.Unavailable();
            }
            JsonNode content = JSON.readTree(response.body()).path("choices").path(0).path("message").path("content");
            if (!content.isTextual()) {
                LOG.warn("model response has no text content");
                return new ExplanationResult.Unavailable();
            }
            ExplanationResult result = parser.parse(content.textValue(), request);
            if (result instanceof ExplanationResult.Unavailable) {
                LOG.warn("model response could not be parsed into an explanation");
            }
            return result;
        } catch (TimeoutException e) {
            LOG.warn("model request timed out after {} ms", timeout.toMillis());
            return new ExplanationResult.Unavailable();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ExplanationResult.Unavailable();
        } catch (Exception | StackOverflowError e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            LOG.warn("model request failed: {}: {}", cause.getClass().getSimpleName(), cause.getMessage());
            return new ExplanationResult.Unavailable();
        } finally {
            if (future != null && !future.isDone()) {
                future.cancel(true);
            }
            inFlight.release();
        }
    }

    private byte[] body(PromptBuilder.Prompt prompt) throws Exception {
        ObjectNode body = JSON.createObjectNode();
        ArrayNode ids = body.putArray("models");
        models.ids().forEach(ids::add);
        ArrayNode messages = body.putArray("messages");
        messages.addObject().put("role", "system").put("content", prompt.system());
        messages.addObject().put("role", "user").put("content", prompt.user());
        body.put("temperature", 0.2);
        return JSON.writeValueAsString(body).getBytes(StandardCharsets.UTF_8);
    }
}
