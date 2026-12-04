package dev.seance.core.ast;

import java.util.Objects;

public record Accept(Identifier target, int line, int column, String statementText) implements Statement {

    public Accept {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(statementText, "statementText");
    }
}
