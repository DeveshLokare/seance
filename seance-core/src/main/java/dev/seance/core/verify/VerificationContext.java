package dev.seance.core.verify;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Per-verification resources: the temp root, the process registry and the I/O threads. {@link #close()} kills
 * leftover processes, closes resources and deletes every directory, whatever the verdict.
 */
final class VerificationContext implements AutoCloseable {

    /** Deletes one path; replaceable in tests to simulate a Windows file lock. */
    @FunctionalInterface
    interface Deleter {
        void delete(Path path) throws IOException;
    }

    private static final Logger LOG = LoggerFactory.getLogger(VerificationContext.class);
    private static final long DELETE_RETRY_MILLIS = 50;
    private static final long DELETE_DEADLINE_MILLIS = 2_000;

    private final ProcessLauncher launcher;
    private final Deleter deleter;
    private final Path root;
    private final Set<Path> directories = new LinkedHashSet<>();
    private final List<Process> processes = new ArrayList<>();
    private final Set<Long> pids = new LinkedHashSet<>();
    private final List<AutoCloseable> resources = new ArrayList<>();
    private final ExecutorService io;
    private final AtomicInteger directoryCounter = new AtomicInteger();
    private boolean closed;

    private VerificationContext(ProcessLauncher launcher, Deleter deleter, Path root) {
        this.launcher = launcher;
        this.deleter = deleter;
        this.root = root;
        this.directories.add(root);
        AtomicInteger threads = new AtomicInteger();
        this.io = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "seance-verify-io-" + threads.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
    }

    static VerificationContext open(ProcessLauncher launcher) {
        return open(launcher, Files::delete);
    }

    static VerificationContext open(ProcessLauncher launcher, Deleter deleter) {
        try {
            return new VerificationContext(launcher, deleter, Files.createTempDirectory("seance-verify-"));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create the verification temp directory", e);
        }
    }

    Path root() {
        return root;
    }

    /** A fresh subdirectory of the root (a Verification_Temp_Dir). */
    synchronized Path newDirectory(String prefix) {
        try {
            Path dir = Files.createDirectory(root.resolve(prefix + directoryCounter.incrementAndGet()));
            directories.add(dir);
            return dir;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create a verification temp directory", e);
        }
    }

    synchronized boolean owns(Path directory) {
        return directories.contains(directory);
    }

    /** Registers a started process so that {@link #close()} can stop leftovers. */
    synchronized void register(Process process) {
        processes.add(process);
        pids.add(process.pid());
    }

    /** Registers a resource (for example a CompilationResult) that {@link #close()} closes. */
    synchronized void register(AutoCloseable resource) {
        resources.add(resource);
    }

    ExecutorService io() {
        return io;
    }

    ProcessLauncher launcher() {
        return launcher;
    }

    /** Kills the process and its descendants, recording every pid seen. */
    void killTree(Process process) {
        launcher.killTree(process, this::recordPid);
    }

    private synchronized void recordPid(long pid) {
        pids.add(pid);
    }

    synchronized List<Long> startedPids() {
        return List.copyOf(pids);
    }

    synchronized List<Path> createdDirectories() {
        return List.copyOf(directories);
    }

    @Override
    public void close() {
        List<Process> toKill;
        List<AutoCloseable> toClose;
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            toKill = new ArrayList<>(processes);
            toClose = new ArrayList<>(resources);
        }
        for (Process p : toKill) {
            if (p.isAlive() || p.descendants().findAny().isPresent()) {
                killTree(p);
            }
        }
        for (AutoCloseable resource : toClose) {
            try {
                resource.close();
            } catch (Exception e) {
                LOG.warn("Cannot close a verification resource", e);
            }
        }
        io.shutdownNow();
        try {
            io.awaitTermination(1, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        deleteDirectories();
    }

    private void deleteDirectories() {
        List<Path> pending = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(pending::add);
        } catch (IOException | UncheckedIOException e) {
            LOG.warn("Cannot list {}", root, e);
            return;
        }
        long deadline = System.nanoTime() + DELETE_DEADLINE_MILLIS * 1_000_000;
        IOException last = null;
        while (!pending.isEmpty()) {
            List<Path> failed = new ArrayList<>();
            for (Path path : pending) {
                try {
                    deleter.delete(path);
                } catch (java.nio.file.NoSuchFileException gone) {
                    // Already deleted.
                } catch (IOException e) {
                    failed.add(path);
                    last = e;
                }
            }
            pending = failed;
            if (pending.isEmpty() || System.nanoTime() >= deadline) {
                break;
            }
            try {
                Thread.sleep(DELETE_RETRY_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (!pending.isEmpty()) {
            LOG.warn("Cannot delete {} path(s) under {}, first: {}", pending.size(), root, pending.get(0), last);
        }
    }
}