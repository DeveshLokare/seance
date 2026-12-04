package dev.seance.core.ast;

public sealed interface PerformKind permits PerformOnce, PerformTimes, PerformUntil, PerformVarying {
}
