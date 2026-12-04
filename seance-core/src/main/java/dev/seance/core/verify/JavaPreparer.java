package dev.seance.core.verify;

import java.time.Duration;

/** Compiles generated Java for verification; {@code JavaRunner::prepare} in production. */
@FunctionalInterface
interface JavaPreparer {
    Preparation prepare(String className, String javaSource, VerificationContext ctx, Duration timeout);
}