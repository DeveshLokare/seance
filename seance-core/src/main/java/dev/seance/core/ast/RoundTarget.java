package dev.seance.core.ast;

import java.util.Objects;

/** A receiving operand of an arithmetic statement and whether ROUNDED follows it. */
public record RoundTarget(String name, boolean rounded, int line, int column) {

    public RoundTarget {
        Objects.requireNonNull(name, "name");
    }

    public RoundTarget(String name, boolean rounded) {
        this(name, rounded, 0, 0);
    }
}
