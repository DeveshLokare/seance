package dev.seance.core.ast;

import java.util.Objects;

/**
 * A reference to a data item (or, as a PERFORM target, a paragraph) by its upper-case name.
 * {@code line}/{@code column} locate the reference (0 when synthetic).
 */
public record Identifier(String name, int line, int column) implements Expression, Operand, DisplayOperand {

    public Identifier {
        Objects.requireNonNull(name, "name");
    }

    public Identifier(String name) {
        this(name, 0, 0);
    }
}
