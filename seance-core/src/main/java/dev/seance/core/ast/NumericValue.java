package dev.seance.core.ast;

import java.math.BigDecimal;
import java.util.Objects;

public record NumericValue(BigDecimal value) implements Value {

    public NumericValue {
        Objects.requireNonNull(value, "value");
    }
}
