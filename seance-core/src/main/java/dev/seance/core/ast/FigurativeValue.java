package dev.seance.core.ast;

import java.util.Objects;

public record FigurativeValue(Figurative kind) implements Value {

    public FigurativeValue {
        Objects.requireNonNull(kind, "kind");
    }
}
