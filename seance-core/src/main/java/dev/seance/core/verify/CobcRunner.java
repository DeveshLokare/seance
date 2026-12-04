package dev.seance.core.verify;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Finds GnuCOBOL, compiles COBOL source once with {@code cobc -x}, and runs the binary once per input.
 * Only a file named {@code cobc} or {@code cobc.exe} is ever executed, always directly, never through a shell.
 */
public final class CobcRunner {

    private static final Logger LOG = LoggerFactory.getLogger(CobcRunner.class);
    private static final Pattern VERSION = Pattern.compile("^cobc \\(GnuCOBOL\\) 3\\.\\d+.*");
    private static final Duration VERSION_TIMEOUT = Duration.ofSeconds(5);

    private final String lookupPath;
    private final ProcessLauncher launcher;
    private final String osName;
    private final Object lock = new Object();
    private CobcStatus cached;

    /** Looks up cobc on the PATH of the running JVM. */
    public CobcRunner() {
        this(System.getenv("PATH"));
    }

    /** Looks up cobc on the given PATH string (tests use this to simulate a machine without cobc). */
    public CobcRunner(String lookupPath) {
        this(lookupPath, new ProcessLauncher(), System.getProperty("os.name", ""));
    }

    CobcRunner(String lookupPath, ProcessLauncher launcher, String osName) {
        this.lookupPath = lookupPath;
        this.launcher = launcher;
        this.osName = osName;
    }

    ProcessLauncher launcher() {
        return launcher;
    }

    /** Detects cobc and its version. A success is cached for the life of this runner; a failure is not. */
    public CobcStatus status() {
        synchronized (lock) {
            if (cached != null) {
                return cached;
            }
            CobcStatus status = detect();
            if (status.available()) {
                cached = status;
            }
            return status;
        }
    }

    private CobcStatus detect() {
        CobcLookup.Result found = CobcLookup.find(lookupPath, osName);
        if (found instanceof CobcLookup.BatchWrapper) {
            return CobcStatus.unavailable(CobcLookup.BATCH_WRAPPER_MESSAGE);
        }
        if (!(found instanceof CobcLookup.Found(Path executable))) {
            return unavailable("cobc was not found on PATH");
        }
        try (VerificationContext ctx = VerificationContext.open(launcher)) {
            ProcessRun.Result result = ProcessRun.execute(ctx, List.of(executable.toString(), "--version"),
                    ctx.newDirectory("version-"), Map.of(), VERSION_TIMEOUT);
            if (result.timedOut()) {
                return unavailable("cobc --version did not finish within " + VERSION_TIMEOUT.toSeconds() + " s");
            }
            if (result.exitCode() != 0) {
                return unavailable("cobc --version exited with status " + result.exitCode());
            }
            String text = new String(result.stdout(), StandardCharsets.UTF_8);
            String line = text.lines().findFirst().orElse("").trim();
            if (!VERSION.matcher(line).matches()) {
                return unavailable("found '" + line + "'; GnuCOBOL 3.x is required");
            }
            return CobcStatus.ok(executable, line);
        } catch (IOException e) {
            return unavailable("cobc could not be started: " + e.getMessage());
        }
    }

    private static CobcStatus unavailable(String reason) {
        return CobcStatus.unavailable("GnuCOBOL not available: " + reason);
    }

    /**
     * Compiles {@code cobolSource} once with {@code cobc -x -o prog prog.cbl} (default dialect, fixed format).
     * {@code timeout} is the compile timeout, not the per-run timeout.
     */
    Preparation prepare(String cobolSource, VerificationContext ctx, Duration timeout) {
        CobcStatus status = status();
        if (!status.available()) {
            return new Preparation.Unavailable(status.message());
        }
        Path dir = ctx.newDirectory("cobc-");
        try {
            Files.writeString(dir.resolve("prog.cbl"), cobolSource, StandardCharsets.UTF_8);
            String path = dir.toAbsolutePath().toString();
            ProcessRun.Result result = ProcessRun.execute(ctx,
                    List.of(status.executable().orElseThrow().toString(), "-x", "-o", "prog", "prog.cbl"), dir,
                    Map.of("TMPDIR", path, "TMP", path, "TEMP", path), timeout);
            if (result.timedOut()) {
                return new Preparation.TimedOut();
            }
            Path executable = dir.resolve(CobcLookup.isWindows(osName) ? "prog.exe" : "prog");
            if (result.exitCode() != 0) {
                String diagnostics = diagnostics(result);
                if (isCompilerCrash(diagnostics)) {
                    return new Preparation.CompilerCrashed(diagnostics);
                }
                return new Preparation.Rejected("GnuCOBOL rejected the program", diagnostics);
            }
            if (!Files.isRegularFile(executable)) {
                return new Preparation.Rejected("GnuCOBOL rejected the program",
                        "cobc reported success but wrote no executable");
            }
            return new Preparation.Ready(new CobolSession(ctx, executable));
        } catch (IOException e) {
            LOG.warn("Cannot run cobc", e);
            return new Preparation.Unavailable("GnuCOBOL not available: cobc could not be started: " + e.getMessage());
        }
    }

    /**
     * Whether cobc output says that the compiler itself failed (GnuCOBOL 3.2.0 segfaults on 
     * {@code IF NOT ZERO >= X ** 0}, for example) as opposed to reporting an error in the program.
     */
    static boolean isCompilerCrash(String diagnostics) {
        return diagnostics.contains("Please report this") || diagnostics.contains("(signal)");
    }

    private static String diagnostics(ProcessRun.Result result) {
        byte[] all = new byte[result.stderr().length + result.stdout().length];
        System.arraycopy(result.stderr(), 0, all, 0, result.stderr().length);
        System.arraycopy(result.stdout(), 0, all, result.stderr().length, result.stdout().length);
        int length = Math.min(all.length, BoundedCapture.OUTPUT_CAP);
        return new String(Arrays.copyOf(all, length), StandardCharsets.UTF_8);
    }
}