package dev.seance.core.verify;

import java.time.Duration;

/** Compiles COBOL source for verification; {@code CobcRunner::prepare} in production. */
@FunctionalInterface
interface CobolPreparer {
    Preparation prepare(String cobolSource, VerificationContext ctx, Duration timeout);
}