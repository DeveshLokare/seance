package dev.seance.core.ast;

/** A VALUE clause. */
public sealed interface Value permits NumericValue, StringValue, FigurativeValue {
}
