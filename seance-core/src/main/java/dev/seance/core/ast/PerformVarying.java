package dev.seance.core.ast;

import java.util.Objects;

public record PerformVarying(Identifier control, Operand from, Operand by, Condition until) implements PerformKind {

    public PerformVarying {
        Objects.requireNonNull(control, "control");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(by, "by");
        Objects.requireNonNull(until, "until");
    }
}
