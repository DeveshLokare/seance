package dev.seance.core.ast;

import java.util.Objects;

public record Goback(int line, int column, String statementText) implements Statement {

    public Goback {
        Objects.requireNonNull(statementText, "statementText");
    }
}
