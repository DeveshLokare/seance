package dev.seance.core.ast;

import java.util.Objects;

public record PerformUntil(Condition until) implements PerformKind {

    public PerformUntil {
        Objects.requireNonNull(until, "until");
    }
}
