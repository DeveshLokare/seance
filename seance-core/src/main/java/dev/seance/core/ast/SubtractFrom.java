package dev.seance.core.ast;

import java.util.List;
import java.util.Objects;

/** {@code SUBTRACT a b ... FROM c [ROUNDED]}: c = c - sum(subtrahends). */
public record SubtractFrom(List<Operand> subtrahends, RoundTarget target, int line, int column, String statementText) implements Statement {

    public SubtractFrom {
        subtrahends = List.copyOf(subtrahends);
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(statementText, "statementText");
    }
}
