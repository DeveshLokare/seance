package dev.seance.core.ast;

import java.util.Objects;

public record Not(Condition inner) implements Condition {

    public Not {
        Objects.requireNonNull(inner, "inner");
    }
}
