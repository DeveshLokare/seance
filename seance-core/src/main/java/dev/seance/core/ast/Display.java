package dev.seance.core.ast;

import java.util.List;
import java.util.Objects;

public record Display(List<DisplayOperand> operands, boolean noAdvancing, int line, int column, String statementText) implements Statement {

    public Display {
        operands = List.copyOf(operands);
        Objects.requireNonNull(statementText, "statementText");
    }
}
