package dev.seance.core.verify;

/** How one Run of a program ended. */
public enum OutcomeKind {
    /** The program ended normally. */
    COMPLETED,
    /** The Run reached the per-run timeout and was stopped. */
    TIMEOUT,
    /** The program ended abnormally. */
    CRASHED,
    /** The Run wrote more than the 64 KB output cap to stdout and was stopped. */
    OUTPUT_LIMIT
}