package dev.seance.core.ast;

import java.util.Objects;

public record Or(Condition left, Condition right) implements Condition {

    public Or {
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
    }
}
