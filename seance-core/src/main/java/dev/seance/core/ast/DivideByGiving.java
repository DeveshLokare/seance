package dev.seance.core.ast;

import java.util.Objects;

/** {@code DIVIDE a BY b GIVING c [ROUNDED]}: c = a / b. */
public record DivideByGiving(Operand dividend, Operand divisor, RoundTarget giving, int line, int column, String statementText)
        implements Statement {

    public DivideByGiving {
        Objects.requireNonNull(dividend, "dividend");
        Objects.requireNonNull(divisor, "divisor");
        Objects.requireNonNull(giving, "giving");
        Objects.requireNonNull(statementText, "statementText");
    }
}
