package dev.seance.core.ast;

import java.util.Objects;

public record Continue(int line, int column, String statementText) implements Statement {

    public Continue {
        Objects.requireNonNull(statementText, "statementText");
    }
}
