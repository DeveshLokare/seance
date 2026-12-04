package dev.seance.core.ast;

import java.util.List;
import java.util.Objects;

/** {@code ADD a b ... GIVING c [ROUNDED]}: c = sum(addends). */
public record AddGiving(List<Operand> addends, RoundTarget giving, int line, int column, String statementText) implements Statement {

    public AddGiving {
        addends = List.copyOf(addends);
        Objects.requireNonNull(giving, "giving");
        Objects.requireNonNull(statementText, "statementText");
    }
}
