package dev.seance.core.ast;

import java.util.Objects;

public record And(Condition left, Condition right) implements Condition {

    public And {
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
    }
}
