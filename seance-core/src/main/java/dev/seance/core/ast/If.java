package dev.seance.core.ast;

import java.util.List;
import java.util.Objects;

public record If(Condition condition, List<Statement> thenBranch, List<Statement> elseBranch, int line, int column, String statementText)
        implements Statement {

    public If {
        Objects.requireNonNull(condition, "condition");
        thenBranch = List.copyOf(thenBranch);
        elseBranch = List.copyOf(elseBranch);
        Objects.requireNonNull(statementText, "statementText");
    }
}
