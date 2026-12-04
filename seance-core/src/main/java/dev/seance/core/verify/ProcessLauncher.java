package dev.seance.core.verify;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.LongConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The only class in seance-core that calls {@link ProcessBuilder}. It enforces the argument-list rule, the
 * working-directory rule and the tree kill from tech.md "Executing untrusted code".
 */
class ProcessLauncher {

    private static final Logger LOG = LoggerFactory.getLogger(ProcessLauncher.class);
    private static final Set<String> SHELLS =
            Set.of("sh", "bash", "dash", "zsh", "csh", "ksh", "fish", "cmd", "powershell", "pwsh");
    private static final long KILL_WAIT_MILLIS = 2_000;

    /**
     * Starts {@code command} directly (no shell). {@code workingDirectory} must come from
     * {@link VerificationContext#newDirectory}.
     *
     * @throws IllegalArgumentException for a shell, a batch file, an empty command or a foreign directory
     */
    Process start(VerificationContext ctx, List<String> command, Path workingDirectory,
                  Map<String, String> environmentChanges, Set<String> environmentRemovals) throws IOException {
        if (command.isEmpty()) {
            throw new IllegalArgumentException("Empty command");
        }
        rejectShell(command.get(0));
        if (!ctx.owns(workingDirectory)) {
            throw new IllegalArgumentException("Working directory was not created by the verification context: "
                    + workingDirectory);
        }
        ProcessBuilder builder = new ProcessBuilder(List.copyOf(command));
        builder.directory(workingDirectory.toFile());
        Map<String, String> env = builder.environment();
        environmentRemovals.forEach(env::remove);
        env.putAll(environmentChanges);
        Process process = builder.start();
        ctx.register(process);
        return process;
    }

    private static void rejectShell(String executable) {
        // Either separator, whatever the host: a Windows path is still a Windows path when this runs on Linux.
        String name = executable.substring(Math.max(executable.lastIndexOf('/'), executable.lastIndexOf('\\')) + 1)
                .toLowerCase(Locale.ROOT);
        if (name.endsWith(".bat") || name.endsWith(".cmd")) {
            throw new IllegalArgumentException("Batch files are not started: " + executable);
        }
        String base = name.endsWith(".exe") ? name.substring(0, name.length() - 4) : name;
        if (SHELLS.contains(base)) {
            throw new IllegalArgumentException("A shell or command interpreter is not started: " + executable);
        }
    }

    void killTree(Process process) {
        killTree(process, pid -> { });
    }

    /**
     * Kills {@code process} and every descendant. Descendants are snapshotted before the root dies, because on
     * Linux orphans are re-parented to PID 1 afterwards. Every pid seen is passed to {@code seen}.
     */
    void killTree(Process process, LongConsumer seen) {
        Set<ProcessHandle> victims = new LinkedHashSet<>();
        process.descendants().forEach(victims::add);
        seen.accept(process.pid());
        process.destroyForcibly();
        // Children that were spawned between the snapshot and the kill.
        for (ProcessHandle handle : new ArrayList<>(victims)) {
            handle.descendants().forEach(victims::add);
        }
        for (ProcessHandle handle : victims) {
            seen.accept(handle.pid());
            handle.destroyForcibly();
        }
        List<CompletableFuture<?>> exits = new ArrayList<>();
        exits.add(process.onExit());
        victims.forEach(h -> exits.add(h.onExit()));
        try {
            CompletableFuture.allOf(exits.toArray(CompletableFuture[]::new)).get(KILL_WAIT_MILLIS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            if (process.isAlive()) {
                LOG.warn("Process {} did not end within {} ms of destroyForcibly", process.pid(), KILL_WAIT_MILLIS);
            }
            victims.stream().filter(ProcessHandle::isAlive)
                    .forEach(h -> LOG.warn("Descendant process {} survived destroyForcibly", h.pid()));
        }
    }
}