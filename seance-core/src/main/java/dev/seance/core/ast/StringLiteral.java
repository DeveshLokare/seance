package dev.seance.core.ast;

import java.util.Objects;

public record StringLiteral(String value, int line, int column) implements Expression, DisplayOperand {

    public StringLiteral {
        Objects.requireNonNull(value, "value");
    }

    public StringLiteral(String value) {
        this(value, 0, 0);
    }
}
