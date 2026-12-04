package dev.seance.core.verify;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** Runs a child process to completion with a timeout and bounded output capture. No stdin is written. */
final class ProcessRun {

    /** {@code exitCode} is meaningless when {@code timedOut}. */
    record Result(boolean timedOut, int exitCode, byte[] stdout, byte[] stderr) {
    }

    private ProcessRun() {
    }

    static Result execute(VerificationContext ctx, List<String> command, Path directory,
                          Map<String, String> environmentChanges, Duration timeout) throws IOException {
        Process process = ctx.launcher().start(ctx, command, directory, environmentChanges, Set.of());
        try {
            process.getOutputStream().close();
        } catch (IOException ignored) {
            // The child may already have exited.
        }
        BoundedCapture out = BoundedCapture.start(process.getInputStream(), BoundedCapture.OUTPUT_CAP, ctx.io(), null);
        BoundedCapture err = BoundedCapture.start(process.getErrorStream(), BoundedCapture.OUTPUT_CAP, ctx.io(), null);
        boolean exited;
        try {
            exited = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            ctx.killTree(process);
            Thread.currentThread().interrupt();
            return new Result(true, -1, out.bytes(), err.bytes());
        }
        if (!exited) {
            ctx.killTree(process);
        }
        out.awaitEnd(Duration.ofSeconds(1));
        err.awaitEnd(Duration.ofSeconds(1));
        return new Result(!exited, exited ? process.exitValue() : -1, out.bytes(), err.bytes());
    }
}