package dev.seance.web.llm;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The Daily_Cap: at most {@code cap} model requests per UTC day. A slot is taken before a request is sent, so
 * failed, timed-out and rate-limited requests count too. The counter resets at 00:00 UTC.
 */
public final class DailyCap {

    private record State(LocalDate day, int used) {
    }

    private final int cap;
    private final Clock clock;
    private final AtomicReference<State> state;

    public DailyCap(int cap, Clock clock) {
        if (cap < 0) {
            throw new IllegalArgumentException("cap must not be negative");
        }
        this.cap = cap;
        this.clock = clock;
        this.state = new AtomicReference<>(new State(today(), 0));
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    /** Takes one slot for today; false when today's slots are spent. */
    public boolean tryAcquire() {
        while (true) {
            State current = state.get();
            LocalDate day = today();
            State fresh = current.day().equals(day) ? current : new State(day, 0);
            if (fresh.used() >= cap) {
                if (fresh != current) {
                    state.compareAndSet(current, fresh);
                }
                return false;
            }
            if (state.compareAndSet(current, new State(day, fresh.used() + 1))) {
                return true;
            }
        }
    }

    /** Slots used today. */
    public int used() {
        State current = state.get();
        return current.day().equals(today()) ? current.used() : 0;
    }

    public int cap() {
        return cap;
    }
}
