package dev.seance.core.ast;

import java.util.Objects;

/** {@code DIVIDE a INTO b [ROUNDED]}: b = b / a. */
public record DivideInto(Operand divisor, RoundTarget target, int line, int column, String statementText) implements Statement {

    public DivideInto {
        Objects.requireNonNull(divisor, "divisor");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(statementText, "statementText");
    }
}
