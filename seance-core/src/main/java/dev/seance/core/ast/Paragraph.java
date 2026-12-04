package dev.seance.core.ast;

import java.util.List;
import java.util.Objects;

public record Paragraph(String name, List<Statement> statements, int line, int column) {

    public Paragraph {
        Objects.requireNonNull(name, "name");
        statements = List.copyOf(statements);
    }

    public Paragraph(String name, List<Statement> statements) {
        this(name, statements, 0, 0);
    }
}
