package dev.seance.core.verify;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/** A compiled COBOL program; every Test_Input runs in its own child process and fresh working directory. */
final class CobolSession implements RunSession {

    private final VerificationContext ctx;
    private final Path executable;

    CobolSession(VerificationContext ctx, Path executable) {
        this.ctx = ctx;
        this.executable = executable.toAbsolutePath();
    }

    @Override
    public RunOutcome run(TestInput input, Duration timeout) {
        Path runDir = ctx.newDirectory("run-");
        Process process;
        try {
            process = ctx.launcher().start(ctx, List.of(executable.toString()), runDir, Map.of(), Set.of());
        } catch (IOException e) {
            throw new HarnessUnavailableException("the compiled COBOL program could not be started", e);
        }
        byte[] stdin = input.stdinBytes();
        ctx.io().submit(() -> {
            try (OutputStream out = process.getOutputStream()) {
                out.write(stdin);
            } catch (IOException ignored) {
                // The program exited before reading all of its input.
            }
        });
        BoundedCapture out = BoundedCapture.start(process.getInputStream(), BoundedCapture.OUTPUT_CAP, ctx.io(),
                () -> ctx.killTree(process));
        BoundedCapture err = BoundedCapture.start(process.getErrorStream(), BoundedCapture.OUTPUT_CAP, ctx.io(), null);
        boolean exited;
        try {
            exited = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            ctx.killTree(process);
            Thread.currentThread().interrupt();
            return RunOutcome.of(OutcomeKind.CRASHED, out.bytes());
        }
        OutcomeKind kind;
        if (out.overflowed()) {
            kind = OutcomeKind.OUTPUT_LIMIT;
            if (process.isAlive()) {
                ctx.killTree(process);
            }
        } else if (!exited) {
            ctx.killTree(process);
            kind = OutcomeKind.TIMEOUT;
        } else {
            kind = process.exitValue() == 0 ? OutcomeKind.COMPLETED : OutcomeKind.CRASHED;
        }
        out.awaitEnd(Duration.ofSeconds(1));
        err.awaitEnd(Duration.ofSeconds(1));
        RunOutcome outcome = RunOutcome.of(kind, out.bytes());
        deleteQuietly(runDir);
        return outcome;
    }

    private static void deleteQuietly(Path dir) {
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException | RuntimeException ignored) {
            // The context deletes whatever is left when the verification ends.
        }
    }

    @Override
    public void close() {
        // Nothing to release: every process ended in run(), and the context deletes the directories.
    }
}