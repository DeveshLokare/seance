package dev.seance.core.ast;

import java.util.Objects;

/** {@code MULTIPLY a BY b [ROUNDED]}: b = a * b (the result goes into b). */
public record MultiplyBy(Operand multiplier, RoundTarget target, int line, int column, String statementText) implements Statement {

    public MultiplyBy {
        Objects.requireNonNull(multiplier, "multiplier");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(statementText, "statementText");
    }
}
