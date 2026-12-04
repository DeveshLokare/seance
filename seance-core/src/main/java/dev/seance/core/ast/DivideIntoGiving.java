package dev.seance.core.ast;

import java.util.Objects;

/** {@code DIVIDE a INTO b GIVING c [ROUNDED]}: c = b / a. */
public record DivideIntoGiving(Operand divisor, Operand dividend, RoundTarget giving, int line, int column, String statementText)
        implements Statement {

    public DivideIntoGiving {
        Objects.requireNonNull(divisor, "divisor");
        Objects.requireNonNull(dividend, "dividend");
        Objects.requireNonNull(giving, "giving");
        Objects.requireNonNull(statementText, "statementText");
    }
}
