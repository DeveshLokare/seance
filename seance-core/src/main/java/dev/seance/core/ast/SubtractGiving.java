package dev.seance.core.ast;

import java.util.List;
import java.util.Objects;

/** {@code SUBTRACT a ... FROM b GIVING c [ROUNDED]}: c = b - sum(subtrahends). */
public record SubtractGiving(List<Operand> subtrahends, Operand minuend, RoundTarget giving, int line, int column, String statementText)
        implements Statement {

    public SubtractGiving {
        subtrahends = List.copyOf(subtrahends);
        Objects.requireNonNull(minuend, "minuend");
        Objects.requireNonNull(giving, "giving");
        Objects.requireNonNull(statementText, "statementText");
    }
}
