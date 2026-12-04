package dev.seance.core.verify;

/** The overall result of a verification. */
public enum Verdict {
    /** Every run matched GnuCOBOL. */
    PASSED,
    /** At least one run differs, or a compiler rejected the program. */
    FAILED,
    /** No difference found, but not every run could be compared. */
    INCONCLUSIVE,
    /** A tool needed for verification is missing or cannot start. */
    UNAVAILABLE,
    /** Both verification permits were taken. */
    BUSY
}