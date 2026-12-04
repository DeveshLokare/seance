package dev.seance.core.ast;

import java.util.List;
import java.util.Objects;

/** {@code ADD a b ... TO c [ROUNDED] d [ROUNDED] ...}: each target = target + sum(addends). */
public record AddTo(List<Operand> addends, List<RoundTarget> targets, int line, int column, String statementText) implements Statement {

    public AddTo {
        addends = List.copyOf(addends);
        targets = List.copyOf(targets);
        Objects.requireNonNull(statementText, "statementText");
    }
}
