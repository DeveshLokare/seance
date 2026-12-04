package dev.seance.core.ast;

import java.util.Objects;

public record SignCondition(Expression operand, Sign sign, boolean negated) implements Condition {

    public SignCondition {
        Objects.requireNonNull(operand, "operand");
        Objects.requireNonNull(sign, "sign");
    }
}
