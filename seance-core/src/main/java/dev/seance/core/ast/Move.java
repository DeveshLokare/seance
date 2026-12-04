package dev.seance.core.ast;

import java.util.List;
import java.util.Objects;

public record Move(DisplayOperand source, List<Identifier> targets, int line, int column, String statementText) implements Statement {

    public Move {
        Objects.requireNonNull(source, "source");
        targets = List.copyOf(targets);
        Objects.requireNonNull(statementText, "statementText");
    }
}
