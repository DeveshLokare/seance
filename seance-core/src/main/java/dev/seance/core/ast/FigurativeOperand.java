package dev.seance.core.ast;

import java.util.Objects;

public record FigurativeOperand(Figurative kind, int line, int column) implements Expression, DisplayOperand {

    public FigurativeOperand {
        Objects.requireNonNull(kind, "kind");
    }

    public FigurativeOperand(Figurative kind) {
        this(kind, 0, 0);
    }
}
