package dev.seance.core.ast;

/** A numeric or identifier sending operand of a statement. */
public sealed interface Operand permits Identifier, NumberLiteral {
}
