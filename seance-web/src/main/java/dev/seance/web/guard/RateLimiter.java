package dev.seance.web.guard;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A sliding-window log: at most {@code limit} requests per client in any 60 seconds. Rejected requests are not
 * recorded, so retrying cannot extend a block. Holds at most {@code maxClients} clients: expired ones are
 * removed first, then the least recently used. JDK classes only.
 */
public final class RateLimiter {

    static final Duration WINDOW = Duration.ofSeconds(60);

    /** The outcome of one {@link #tryAcquire}. */
    public sealed interface Decision {
        record Allowed() implements Decision {
        }

        record Rejected(long retryAfterSeconds) implements Decision {
        }
    }

    private final int limit;
    private final int maxClients;
    private final Clock clock;
    private final LinkedHashMap<String, ArrayDeque<Instant>> clients = new LinkedHashMap<>(16, 0.75f, true);

    public RateLimiter(int limit, int maxClients, Clock clock) {
        if (limit < 1 || maxClients < 1) {
            throw new IllegalArgumentException("limit and maxClients must be positive");
        }
        this.limit = limit;
        this.maxClients = maxClients;
        this.clock = clock;
    }

    public synchronized Decision tryAcquire(String client) {
        Instant now = clock.instant();
        Instant cutoff = now.minus(WINDOW);
        ArrayDeque<Instant> log = clients.get(client);
        if (log == null) {
            makeRoom(cutoff);
            log = new ArrayDeque<>();
            clients.put(client, log);
        }
        while (!log.isEmpty() && !log.peekFirst().isAfter(cutoff)) {
            log.pollFirst();
        }
        if (log.size() >= limit) {
            Duration wait = Duration.between(now, log.peekFirst().plus(WINDOW));
            long seconds = (wait.toMillis() + 999) / 1000;
            return new Decision.Rejected(Math.max(1, seconds));
        }
        log.addLast(now);
        return new Decision.Allowed();
    }

    /** Clients currently tracked. */
    public synchronized int size() {
        return clients.size();
    }

    private void makeRoom(Instant cutoff) {
        if (clients.size() < maxClients) {
            return;
        }
        Iterator<Map.Entry<String, ArrayDeque<Instant>>> it = clients.entrySet().iterator();
        while (it.hasNext()) {
            ArrayDeque<Instant> log = it.next().getValue();
            if (log.isEmpty() || !log.peekLast().isAfter(cutoff)) {
                it.remove();
            }
        }
        if (clients.size() >= maxClients) {
            Iterator<String> eldest = clients.keySet().iterator();
            eldest.next();
            eldest.remove();
        }
    }
}
