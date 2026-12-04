package dev.seance.web.service;

import dev.seance.core.explain.Explanation;
import dev.seance.core.explain.ExplanationResult;
import dev.seance.core.explain.ExplanationService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * A test-controlled {@link ExplanationService}: each call returns {@code "<sha256 of source>#<call number>"},
 * except the first call for a source listed in {@link #FAIL_FIRST}, which is Unavailable.
 */
@TestConfiguration(proxyBeanMethods = false)
public class FakeExplanationConfig {

    public static final AtomicInteger CALLS = new AtomicInteger();
    public static final Map<String, Boolean> FAIL_FIRST = new ConcurrentHashMap<>();
    public static final Map<String, AtomicInteger> CALLS_PER_SOURCE = new ConcurrentHashMap<>();

    @Bean
    @Primary
    ExplanationService fakeExplanationService() {
        return request -> {
            int call = CALLS.incrementAndGet();
            String source = request.cobolSource();
            int forSource = CALLS_PER_SOURCE.computeIfAbsent(source, s -> new AtomicInteger()).incrementAndGet();
            if (forSource == 1 && FAIL_FIRST.getOrDefault(source, false)) {
                return new ExplanationResult.Unavailable();
            }
            return new ExplanationResult.Explained(new Explanation(Hashes.sha256(source) + "#" + call, List.of(),
                    new LinkedHashMap<>()));
        };
    }
}
