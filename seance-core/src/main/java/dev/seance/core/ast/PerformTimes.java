package dev.seance.core.ast;

import java.util.Objects;

public record PerformTimes(Operand count) implements PerformKind {

    public PerformTimes {
        Objects.requireNonNull(count, "count");
    }
}
