package dev.seance.core.ast;

import java.util.List;
import java.util.Objects;

public record Program(String programId, List<DataItem> workingStorage, List<Statement> leadingStatements,
                      List<Paragraph> paragraphs, int line) {

    public Program {
        Objects.requireNonNull(programId, "programId");
        workingStorage = List.copyOf(workingStorage);
        leadingStatements = List.copyOf(leadingStatements);
        paragraphs = List.copyOf(paragraphs);
    }
}
