package dev.seance.core.verify;

import java.util.OptionalInt;

/**
 * @param firstDifferenceLine 1-based number of the first line at which the normalized outputs differ; empty
 *                            when they are equal
 */
public record RunComparison(ComparisonKind kind, OptionalInt firstDifferenceLine) {
}