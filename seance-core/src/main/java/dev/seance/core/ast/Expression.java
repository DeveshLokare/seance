package dev.seance.core.ast;

/**
 * An arithmetic expression, or an operand of a relational condition. {@link StringLiteral} and
 * {@link FigurativeOperand} are only meaningful in conditions (`GRADE = 'A'`, `X = ZERO`); the Validator
 * rejects them in arithmetic.
 */
public sealed interface Expression permits NumberLiteral, Identifier, UnaryMinus, BinaryOp, StringLiteral, FigurativeOperand {
}
