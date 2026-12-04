package dev.seance.core.ast;

import java.util.Objects;

public record StopRun(int line, int column, String statementText) implements Statement {

    public StopRun {
        Objects.requireNonNull(statementText, "statementText");
    }
}
