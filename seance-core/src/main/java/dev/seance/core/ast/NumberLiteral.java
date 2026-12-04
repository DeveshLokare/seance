package dev.seance.core.ast;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * A numeric literal. {@code text} is the spelling in the source (for example {@code 007} or
 * {@code +4.0}); DISPLAY and MOVE to an alphanumeric item need it, because GnuCOBOL uses the digits as
 * written. {@code line}/{@code column} locate the literal (0 when synthetic).
 */
public record NumberLiteral(BigDecimal value, int line, int column, String text)
        implements Expression, Operand, DisplayOperand {

    public NumberLiteral {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(text, "text");
    }

    public NumberLiteral(BigDecimal value, int line, int column) {
        this(value, line, column, value.toPlainString());
    }

    public NumberLiteral(BigDecimal value) {
        this(value, 0, 0);
    }
}
