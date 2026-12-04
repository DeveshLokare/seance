package dev.seance.core.verify;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs Test_Inputs through at most one live Batch_Child at a time. A child is started on demand, sent one
 * Input_Frame at a time, and replaced after a timeout, a crash or a protocol error.
 */
final class JavaSession implements RunSession {

    private static final Logger LOG = LoggerFactory.getLogger(JavaSession.class);
    private static final Set<String> REMOVED_ENVIRONMENT = Set.of("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS");
    private static final long WATCHDOG_GRACE_NANOS = TimeUnit.MILLISECONDS.toNanos(250);
    private static final Duration EXIT_AFTER_WAIT = Duration.ofSeconds(1);

    /** The live Batch_Child and its frame queue. */
    private static final class Child {
        final Process process;
        final OutputStream stdin;
        final BlockingQueue<Object> frames = new LinkedBlockingQueue<>();
        final BoundedCapture stderr;
        final long startNanos = System.nanoTime();
        /** The watchdog kills the child after this time: start-up, then each run's deadline. */
        volatile long deadlineNanos;
        int results;

        Child(Process process, OutputStream stdin, BoundedCapture stderr) {
            this.process = process;
            this.stdin = stdin;
            this.stderr = stderr;
        }

    }

    private final VerificationContext ctx;
    private final ProcessLauncher launcher;
    private final Path javaHome;
    private final Path runtimeEntry;
    private final Path classesDir;
    private final String className;

    private Child child;
    private int deadChildrenInARow;
    private Duration lastTimeout = Duration.ofSeconds(5);
    private volatile boolean closed;

    JavaSession(VerificationContext ctx, ProcessLauncher launcher, Path javaHome, Path runtimeEntry,
                Path classesDir, String className) {
        this.ctx = ctx;
        this.launcher = launcher;
        this.javaHome = javaHome;
        this.runtimeEntry = runtimeEntry;
        this.classesDir = classesDir.toAbsolutePath();
        this.className = className;
    }

    @Override
    public synchronized RunOutcome run(TestInput input, Duration timeout) {
        lastTimeout = timeout;
        long timeoutNanos = timeout.toNanos();
        if (child == null) {
            child = startChild(timeout);
        }
        Child current = child;

        long deadline = System.nanoTime() + timeoutNanos; // the run's clock starts when the frame is handed over
        current.deadlineNanos = deadline;
        ctx.io().submit(() -> {
            try {
                HarnessFrames.writeInput(current.stdin, input);
            } catch (IOException ignored) {
                // The child ended; the reader reports Eof.
            }
        });
        Object frame = poll(current, deadline);

        if (frame instanceof HarnessFrames.Result result) {
            current.deadlineNanos = Long.MAX_VALUE; // idle until the next run
            current.results++;
            deadChildrenInARow = 0;
            if (result.exitAfter()) {
                waitForExit(current.process, EXIT_AFTER_WAIT);
                discard(current);
            }
            return RunOutcome.of(result.kind(), result.stdout());
        }
        if (frame == null) {
            LOG.debug("Java run timed out after {} ms", timeout.toMillis());
            discard(current);
            return new RunOutcome(OutcomeKind.TIMEOUT, "");
        }
        // Eof, a protocol error, or an unexpected Ready frame: the child is gone or cannot be trusted.
        LOG.debug("Batch_Child ended during a run: {}", frame);
        discard(current);
        if (current.results == 0 && ++deadChildrenInARow >= 2) {
            throw new HarnessUnavailableException("the Java harness could not be started");
        }
        return new RunOutcome(OutcomeKind.CRASHED, "");
    }

    private Object poll(Child c, long deadlineNanos) {
        try {
            long remaining = deadlineNanos - System.nanoTime();
            return remaining <= 0 ? c.frames.poll() : c.frames.poll(remaining, TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    private void discard(Child c) {
        ctx.killTree(c.process);
        if (child == c) {
            child = null;
        }
        byte[] err = c.stderr.bytes();
        if (err.length > 0 && LOG.isDebugEnabled()) {
            LOG.debug("Batch_Child stderr: {}", new String(err, StandardCharsets.UTF_8));
        }
    }

    private static void waitForExit(Process p, Duration d) {
        try {
            p.waitFor(d.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private Child startChild(Duration timeout) {
        Path dir = ctx.newDirectory("jvm-");
        List<String> command = new ArrayList<>();
        command.add(javaHome.resolve("bin").resolve(
                CobcLookup.isWindows(System.getProperty("os.name")) ? "java.exe" : "java").toString());
        command.addAll(List.of("-Xmx64m", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", "-XX:-UsePerfData",
                "-Xshare:auto", "-Djava.io.tmpdir=" + dir.toAbsolutePath(), "-cp", runtimeEntry.toString(),
                JavaRunner.HARNESS_CLASS, classesDir.toString(), className));
        Process process;
        try {
            process = launcher.start(ctx, command, dir, Map.of(), REMOVED_ENVIRONMENT);
        } catch (IOException e) {
            throw new HarnessUnavailableException("the Java harness could not be started", e);
        }
        Child c = new Child(process, new BufferedOutputStream(process.getOutputStream()),
                BoundedCapture.start(process.getErrorStream(), BoundedCapture.OUTPUT_CAP, ctx.io(), null));
        c.deadlineNanos = c.startNanos + timeout.toNanos();
        InputStream stdout = process.getInputStream();
        ctx.io().submit(() -> readFrames(c, stdout));
        ctx.io().submit(() -> watch(c));

        Object first = poll(c, c.startNanos + timeout.toNanos());
        if (!(first instanceof HarnessFrames.Ready)) {
            LOG.debug("Batch_Child sent no Ready frame: {}", first);
            discard(c);
            child = null;
            throw new HarnessUnavailableException("the Java harness could not be started");
        }
        return c;
    }

    private static void readFrames(Child c, InputStream stdout) {
        try (stdout) {
            while (true) {
                HarnessFrames.Frame frame = HarnessFrames.read(stdout);
                c.frames.add(frame);
                if (frame instanceof HarnessFrames.Eof) {
                    return;
                }
            }
        } catch (IOException e) {
            c.frames.add(e);
        }
    }

    /**
     * Backstop for the time limits: kills the child when start-up or a run outlives its deadline. A pause between
     * two runs does not count, so a session that is used again later still has its child.
     */
    private void watch(Child c) {
        try {
            while (!closed && c.process.isAlive()) {
                long deadline = c.deadlineNanos;
                long remaining = deadline == Long.MAX_VALUE ? Long.MAX_VALUE
                        : deadline + WATCHDOG_GRACE_NANOS - System.nanoTime();
                if (remaining <= 0) {
                    LOG.warn("Batch_Child outlived its time budget; killing it");
                    ctx.killTree(c.process);
                    return;
                }
                TimeUnit.NANOSECONDS.sleep(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(100)));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        Child c = child;
        child = null;
        if (c == null) {
            return;
        }
        try {
            c.stdin.close();
        } catch (IOException ignored) {
            // The child may already be gone.
        }
        long wait = lastTimeout.toNanos();
        try {
            if (!c.process.waitFor(wait, TimeUnit.NANOSECONDS)) {
                ctx.killTree(c.process);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            ctx.killTree(c.process);
        }
    }
}