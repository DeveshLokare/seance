package dev.seance.core.ast;

import java.util.Objects;

public record Compute(Identifier target, boolean rounded, Expression expr, int line, int column, String statementText) implements Statement {

    public Compute {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(expr, "expr");
        Objects.requireNonNull(statementText, "statementText");
    }
}
