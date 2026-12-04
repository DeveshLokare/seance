package dev.seance.core.ast;

import java.util.Objects;

public record BinaryOp(BinOp op, Expression left, Expression right) implements Expression {

    public BinaryOp {
        Objects.requireNonNull(op, "op");
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
    }
}
