package dev.seance.core.verify;

/** The first MISMATCH after the Shrinker looked for a smaller failing input. */
public record ShrunkFailure(FailureDetail detail, int candidatesTried, int candidatesAccepted,
                            boolean budgetExhausted) {
}