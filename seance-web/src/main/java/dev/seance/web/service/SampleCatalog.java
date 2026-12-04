package dev.seance.web.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.seance.core.explain.Explanation;
import dev.seance.web.api.SampleSource;
import dev.seance.web.api.SampleSummary;
import dev.seance.web.llm.ExplanationLimits;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * The Bundled_Samples and their Sample_Explanations, read once from {@code classpath*:samples/} inside the
 * jar, so they work without the repository and without network access.
 */
@Component
public class SampleCatalog {

    public static final Pattern SAMPLE_ID = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");
    static final String CLASSPATH_LOCATION = "classpath*:samples/";

    private static final Logger LOG = LoggerFactory.getLogger(SampleCatalog.class);
    private static final ObjectMapper JSON = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final Map<String, Sample> samples;
    private final Map<String, Explanation> explanations;

    public SampleCatalog() {
        this(new PathMatchingResourcePatternResolver(), CLASSPATH_LOCATION);
    }

    /** @param location a resource location ending with {@code /}, for example {@code file:/tmp/x/samples/} */
    SampleCatalog(ResourcePatternResolver resolver, String location) {
        Map<String, Sample> loaded = new TreeMap<>();
        Map<String, Explanation> byHash = new HashMap<>();
        try {
            for (Resource cbl : resolver.getResources(location + "*.cbl")) {
                String file = cbl.getFilename();
                if (file == null || !file.endsWith(".cbl")) {
                    continue;
                }
                String id = file.substring(0, file.length() - ".cbl".length());
                if (!SAMPLE_ID.matcher(id).matches() || loaded.containsKey(id)) {
                    continue;
                }
                String source = read(cbl);
                Resource md = cbl.createRelative(id + ".md");
                List<String> meta = md.exists() ? read(md).lines().toList() : List.of();
                loaded.put(id, new Sample(id, title(meta, id), description(meta), source));
                Resource explain = cbl.createRelative(id + ".explain.json");
                if (explain.exists()) {
                    loadExplanation(explain, id + ".explain.json", Hashes.normalizedSha256(source))
                            .ifPresent(e -> byHash.put(Hashes.normalizedSha256(source), e));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the bundled samples", e);
        }
        this.samples = Collections.unmodifiableMap(loaded);
        this.explanations = Map.copyOf(byHash);
    }

    /** One Bundled_Sample. */
    public record Sample(String id, String title, String description, String source) {
    }

    /** The on-disk shape of {@code samples/<id>.explain.json}. */
    public record SampleExplanationFile(String sourceSha256, String summary, List<Explanation.Paragraph> paragraphs,
                                        LinkedHashMap<String, String> nameSuggestions) {
    }

    /** Every sample, sorted by id. */
    public List<SampleSummary> list() {
        return samples.values().stream().map(s -> new SampleSummary(s.id(), s.title(), s.description())).toList();
    }

    public Optional<SampleSource> source(String id) {
        return Optional.ofNullable(samples.get(id)).map(s -> new SampleSource(s.id(), s.source()));
    }

    /** The samples by id, in id order. */
    public Map<String, Sample> samples() {
        return samples;
    }

    /** The Sample_Explanation whose source has this SHA-256 (of the text with CRLF replaced by LF). */
    public Optional<Explanation> explanationFor(String normalizedSha256) {
        return Optional.ofNullable(explanations.get(normalizedSha256));
    }

    private static Optional<Explanation> loadExplanation(Resource resource, String name, String expectedHash) {
        try {
            SampleExplanationFile file = JSON.readValue(read(resource), SampleExplanationFile.class);
            if (file == null || file.summary() == null) {
                LOG.warn("Ignoring {}: no summary", name);
                return Optional.empty();
            }
            if (!expectedHash.equals(file.sourceSha256())) {
                LOG.warn("Ignoring {}: sourceSha256 does not match the sample source (regenerate it)", name);
                return Optional.empty();
            }
            Explanation explanation = new Explanation(file.summary(),
                    file.paragraphs() == null ? List.of() : file.paragraphs(),
                    file.nameSuggestions() == null ? new LinkedHashMap<>() : file.nameSuggestions());
            if (!ExplanationLimits.satisfies(explanation)) {
                LOG.warn("Ignoring {}: a field is outside the explanation limits", name);
                return Optional.empty();
            }
            return Optional.of(explanation);
        } catch (IOException | RuntimeException e) {
            LOG.warn("Ignoring {}: it cannot be read ({})", name, e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private static String title(List<String> meta, String id) {
        if (meta.isEmpty() || meta.get(0).isBlank()) {
            return id;
        }
        String first = meta.get(0).strip();
        return first.startsWith("# ") ? first.substring(2).strip() : first;
    }

    private static String description(List<String> meta) {
        return meta.stream().skip(1).filter(l -> !l.isBlank()).map(String::strip).findFirst().orElse("");
    }

    static String read(Resource resource) throws IOException {
        try (InputStream in = resource.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
