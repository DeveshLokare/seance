package dev.seance.web.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.explain.Explanation;
import java.util.LinkedHashMap;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExplanationCacheTest {

    static Explanation e(String summary) {
        return new Explanation(summary, List.of(), new LinkedHashMap<>());
    }

    @Test
    void evictsTheLeastRecentlyUsedEntryAfterReads() {
        ExplanationCache cache = new ExplanationCache(3);
        cache.put("a", e("A"));
        cache.put("b", e("B"));
        cache.put("c", e("C"));
        assertThat(cache.get("a")).isPresent(); // a is now the most recently used
        cache.put("d", e("D"));                 // evicts b
        assertThat(cache.contains("b")).isFalse();
        assertThat(cache.contains("a")).isTrue();
        assertThat(cache.contains("c")).isTrue();
        assertThat(cache.contains("d")).isTrue();
        assertThat(cache.size()).isEqualTo(3);
        cache.get("c");
        cache.put("e", e("E"));                 // evicts a
        assertThat(cache.contains("a")).isFalse();
        assertThat(cache.get("c").orElseThrow().summary()).isEqualTo("C");
    }

    @Test
    void missingKeyIsEmpty() {
        assertThat(new ExplanationCache(1).get("x")).isEmpty();
    }
}
