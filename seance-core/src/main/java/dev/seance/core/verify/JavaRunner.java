package dev.seance.core.verify;

import dev.seance.core.translate.CompilationResult;
import dev.seance.core.translate.CompilerDiagnostic;
import dev.seance.core.translate.JavaCompilation;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.stream.Collectors;
import javax.tools.ToolProvider;

/**
 * Compiles a Generated_Program once and runs it in Batch_Children (child JVMs running the BatchHarness from
 * seance-runtime). The harness is named by string because seance-core does not depend on seance-runtime.
 */
public final class JavaRunner {

    static final String HARNESS_CLASS = "dev.seance.runtime.BatchHarness";

    private final Path runtimeEntry;
    private final ProcessLauncher launcher;
    private final Path javaHome;

    /** {@code runtimeEntry} is the seance-runtime jar or classes directory. */
    public JavaRunner(Path runtimeEntry) {
        this(runtimeEntry, new ProcessLauncher(), Path.of(System.getProperty("java.home")));
    }

    JavaRunner(Path runtimeEntry, ProcessLauncher launcher, Path javaHome) {
        this.runtimeEntry = runtimeEntry.toAbsolutePath();
        this.launcher = launcher;
        this.javaHome = javaHome;
    }

    /** Compiles in-process; {@code timeout} is the compile timeout, not the per-run timeout. */
    Preparation prepare(String className, String javaSource, VerificationContext ctx, Duration timeout) {
        if (ToolProvider.getSystemJavaCompiler() == null) {
            return new Preparation.Unavailable("A JDK is required to verify (javax.tools.JavaCompiler is unavailable)");
        }
        Optional<CompilationResult> compiled = new JavaCompilation(runtimeEntry).compile(className, javaSource, timeout);
        if (compiled.isEmpty()) {
            return new Preparation.TimedOut();
        }
        CompilationResult result = compiled.get();
        ctx.register((AutoCloseable) result);
        if (!result.success()) {
            String diagnostics = result.diagnostics().stream()
                    .map(JavaRunner::describe)
                    .collect(Collectors.joining("\n"));
            return new Preparation.Rejected("The generated Java did not compile", diagnostics);
        }
        return new Preparation.Ready(new JavaSession(ctx, launcher, javaHome, runtimeEntry,
                result.outputDirectory(), className));
    }

    private static String describe(CompilerDiagnostic d) {
        return d.line() + ":" + d.column() + " " + d.message();
    }
}