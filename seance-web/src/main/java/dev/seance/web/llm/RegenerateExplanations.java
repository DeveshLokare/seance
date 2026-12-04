package dev.seance.web.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import dev.seance.core.Seance;
import dev.seance.core.explain.Explanation;
import dev.seance.core.explain.ExplanationRequest;
import dev.seance.core.explain.ExplanationResult;
import dev.seance.core.explain.ExplanationService;
import dev.seance.web.service.Hashes;
import dev.seance.web.service.SampleCatalog;
import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Developer tool (no Spring context): rewrites {@code samples/<id>.explain.json} for every sample with a fresh
 * model explanation. Run through {@code scripts/regenerate-explanations.sh} or {@code .ps1}. Exit status 0 when
 * every sample was explained, 1 when some kept their old file, 2 when {@code SEANCE_LLM_API_KEY} is not set.
 */
public final class RegenerateExplanations {

    private static final Logger LOG = LoggerFactory.getLogger(RegenerateExplanations.class);
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private RegenerateExplanations() {
    }

    public static void main(String[] args) {
        Path samples = Path.of(args.length > 0 ? args[0] : "samples");
        System.exit(run(samples, System.getenv(), null));
    }

    /**
     * @param service the service to use, or null to build an {@link OpenRouterClient} from {@code env}
     * @return the exit status
     */
    static int run(Path samples, Map<String, String> env, ExplanationService service) {
        String key = env.getOrDefault("SEANCE_LLM_API_KEY", "").strip();
        if (service == null && key.isEmpty()) {
            LOG.error("SEANCE_LLM_API_KEY is not set");
            return 2;
        }
        ExplanationService explainer = service != null ? service : new OpenRouterClient(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                        .followRedirects(HttpClient.Redirect.NEVER).build(),
                OpenRouterClient.ENDPOINT, key,
                ModelList.parse(env.get("SEANCE_LLM_MODEL"), env.get("SEANCE_LLM_FALLBACK_MODELS")),
                new DailyCap(1000, Clock.systemUTC()), new ExplanationParser());
        List<Path> files;
        try (Stream<Path> list = Files.list(samples)) {
            files = list.filter(p -> p.getFileName().toString().endsWith(".cbl")).sorted().toList();
        } catch (IOException e) {
            LOG.error("Cannot list {}: {}", samples, e.getMessage());
            return 2;
        }
        int status = 0;
        for (Path cbl : files) {
            String id = cbl.getFileName().toString().replaceFirst("\\.cbl$", "");
            try {
                String source = Files.readString(cbl, StandardCharsets.UTF_8);
                ExplanationResult result = explainer.explain(ExplanationRequest.of(source, Seance.translate(source)));
                if (result instanceof ExplanationResult.Explained(Explanation e) && ExplanationLimits.satisfies(e)) {
                    SampleCatalog.SampleExplanationFile file = new SampleCatalog.SampleExplanationFile(
                            Hashes.normalizedSha256(source), e.summary(), e.paragraphs(),
                            new LinkedHashMap<>(e.nameSuggestions()));
                    Files.writeString(cbl.resolveSibling(id + ".explain.json"),
                            JSON.writeValueAsString(file) + "\n", StandardCharsets.UTF_8);
                    LOG.info("{}: explanation written", id);
                } else {
                    LOG.warn("{}: no explanation ({}); the old file is kept", id, result.getClass().getSimpleName());
                    status = 1;
                }
            } catch (IOException | RuntimeException e) {
                LOG.warn("{}: failed ({}); the old file is kept", id, e.getClass().getSimpleName());
                status = 1;
            }
        }
        return status;
    }
}
