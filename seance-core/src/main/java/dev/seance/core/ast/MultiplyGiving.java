package dev.seance.core.ast;

import java.util.Objects;

/** {@code MULTIPLY a BY b GIVING c [ROUNDED]}: c = a * b. */
public record MultiplyGiving(Operand a, Operand b, RoundTarget giving, int line, int column, String statementText) implements Statement {

    public MultiplyGiving {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");
        Objects.requireNonNull(giving, "giving");
        Objects.requireNonNull(statementText, "statementText");
    }
}
