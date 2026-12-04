package dev.seance.core.ast;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Every PERFORM form. Out-of-line: {@code paragraph} present and {@code inlineBody} empty.
 * Inline: {@code paragraph} empty and the body holds the nested statements.
 */
public record Perform(Optional<Identifier> paragraph, PerformKind kind, List<Statement> inlineBody, int line, int column, String statementText)
        implements Statement {

    public Perform {
        Objects.requireNonNull(paragraph, "paragraph");
        Objects.requireNonNull(kind, "kind");
        inlineBody = List.copyOf(inlineBody);
        Objects.requireNonNull(statementText, "statementText");
        if (paragraph.isPresent() && !inlineBody.isEmpty()) {
            throw new IllegalArgumentException("an out-of-line PERFORM has no inline body");
        }
    }

    public boolean isInline() {
        return paragraph.isEmpty();
    }
}
