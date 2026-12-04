package dev.seance.core.ast;

public sealed interface Condition permits Relational, SignCondition, Not, And, Or {
}
