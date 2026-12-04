package dev.seance.core.ast;

import java.util.Objects;

public record UnaryMinus(Expression operand) implements Expression {

    public UnaryMinus {
        Objects.requireNonNull(operand, "operand");
    }
}
