package dev.seance.web.service;

import dev.seance.core.explain.Explanation;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** The Explanation_Cache: at most {@code capacity} explanations, least recently used evicted first. */
public final class ExplanationCache {

    public static final int DEFAULT_CAPACITY = 256;

    private final LinkedHashMap<String, Explanation> entries;

    public ExplanationCache(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        this.entries = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Explanation> eldest) {
                return size() > capacity;
            }
        };
    }

    /** @param key the SHA-256 hex of the exact source text */
    public synchronized Optional<Explanation> get(String key) {
        return Optional.ofNullable(entries.get(key));
    }

    public synchronized void put(String key, Explanation explanation) {
        entries.put(key, explanation);
    }

    public synchronized int size() {
        return entries.size();
    }

    public synchronized boolean contains(String key) {
        return entries.containsKey(key);
    }
}
