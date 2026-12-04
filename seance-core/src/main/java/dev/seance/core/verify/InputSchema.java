package dev.seance.core.verify;

import java.math.BigDecimal;
import java.util.List;

/**
 * The ACCEPT statements of a program in source order, and the numeric constants that its conditions compare
 * with. A numeric line is more likely to be one of those constants or a neighbour of one, because a decision
 * between two branches changes there.
 */
public record InputSchema(List<SchemaEntry> entries, List<BigDecimal> constants) {

    public InputSchema {
        entries = List.copyOf(entries);
        constants = List.copyOf(constants);
    }

    public InputSchema(List<SchemaEntry> entries) {
        this(entries, List.of());
    }

    public boolean hasRepeatable() {
        return entries.stream().anyMatch(SchemaEntry::repeatable);
    }

    /** The entry that the {@code lineIndex}-th line of a Test_Input is for. */
    public SchemaEntry entryForLine(int lineIndex) {
        return entries.get(lineIndex % entries.size());
    }
}