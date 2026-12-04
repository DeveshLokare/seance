package dev.seance.core.ast;

import java.util.Objects;

public record Relational(Expression left, RelOp op, Expression right) implements Condition {

    public Relational {
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(op, "op");
        Objects.requireNonNull(right, "right");
    }
}
