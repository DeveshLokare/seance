package dev.seance.core.translate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

/**
 * Compiles generated Java in-process with the system compiler, against only the runtime classpath
 * entry. Running the result is not done here (tests may do it in a class loader; production runs
 * children).
 */
public final class JavaCompilation {

    /** Stack size of the compile thread: the front end allows expressions 250 levels deep. */
    private static final long STACK_BYTES = 64L << 20;
    private static final int RUNNING = 0;
    private static final int DONE = 1;
    private static final int ABANDONED = 2;

    private final Path runtimeClasspathEntry;

    public JavaCompilation(Path runtimeClasspathEntry) {
        this.runtimeClasspathEntry = runtimeClasspathEntry;
    }

    /**
     * Compiles without a time limit.
     *
     * @throws IllegalStateException when no system Java compiler exists (a JRE instead of a JDK)
     */
    public CompilationResult compile(String className, String javaSource) {
        return compile(className, javaSource, 0L).orElseThrow();
    }

    /**
     * Compiles, giving up after {@code timeout}. Empty when the compile did not finish in time: the compiler
     * thread is then abandoned (it cannot be stopped safely) and deletes its output directory when it ends.
     *
     * @throws IllegalStateException when no system Java compiler exists (a JRE instead of a JDK)
     */
    public Optional<CompilationResult> compile(String className, String javaSource, Duration timeout) {
        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive, got " + timeout);
        }
        return compile(className, javaSource, Math.max(1L, timeout.toMillis()));
    }

    /** {@code timeoutMillis} 0 waits for ever. */
    private Optional<CompilationResult> compile(String className, String javaSource, long timeoutMillis) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException(
                    "A JDK is required to compile generated Java (javax.tools.JavaCompiler is unavailable)");
        }
        Path out;
        try {
            out = Files.createTempDirectory("seance-javac-");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        AtomicReference<Boolean> ok = new AtomicReference<>(false);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        // RUNNING until the compiler thread ends (DONE) or the caller stops waiting (ABANDONED). When the caller
        // gives up first, the compiler thread deletes the output directory as it ends.
        AtomicInteger state = new AtomicInteger(RUNNING);
        DiagnosticCollector<JavaFileObject> collector = new DiagnosticCollector<>();
        Thread worker = new Thread(null, () -> {
            try (StandardJavaFileManager files = compiler.getStandardFileManager(collector, Locale.ROOT,
                    StandardCharsets.UTF_8)) {
                List<String> options = List.of("--release", "21", "-classpath", runtimeClasspathEntry.toString(),
                        "-d", out.toString(), "-proc:none", "-implicit:none", "-Xlint:none", "-nowarn",
                        "-encoding", "UTF-8");
                JavaFileObject source = new StringSource(className, javaSource);
                ok.set(compiler.getTask(null, files, collector, options, null, List.of(source)).call());
            } catch (IOException e) {
                failure.set(new UncheckedIOException(e));
            } catch (RuntimeException | Error e) {
                failure.set(e);
            } finally {
                if (!state.compareAndSet(RUNNING, DONE)) {
                    deleteQuietly(out);
                }
            }
        }, "seance-javac", STACK_BYTES);
        worker.setDaemon(true); // an abandoned compile must not keep the JVM alive
        worker.start();
        try {
            worker.join(timeoutMillis);
            if (worker.isAlive() && state.compareAndSet(RUNNING, ABANDONED)) {
                worker.interrupt();
                return Optional.empty();
            }
            worker.join(); // finished, or finishing right now
        } catch (InterruptedException e) {
            if (!state.compareAndSet(RUNNING, ABANDONED)) {
                deleteQuietly(out);
            }
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while compiling", e);
        }
        if (failure.get() != null) {
            new CompilationResult(false, out, List.of()).close();
            if (failure.get() instanceof RuntimeException re) {
                throw re;
            }
            throw (Error) failure.get();
        }
        List<CompilerDiagnostic> diagnostics = new ArrayList<>();
        for (Diagnostic<? extends JavaFileObject> d : collector.getDiagnostics()) {
            diagnostics.add(new CompilerDiagnostic(d.getKind().name(), d.getLineNumber(), d.getColumnNumber(),
                    d.getMessage(Locale.ROOT)));
        }
        return Optional.of(new CompilationResult(Boolean.TRUE.equals(ok.get()), out, diagnostics));
    }

    private static void deleteQuietly(Path out) {
        try {
            new CompilationResult(false, out, List.of()).close();
        } catch (RuntimeException ignored) {
            // Best effort: the directory is in the temp area.
        }
    }

    private static final class StringSource extends SimpleJavaFileObject {

        private final String code;

        StringSource(String className, String code) {
            super(URI.create("string:///" + className + ".java"), Kind.SOURCE);
            this.code = code;
        }

        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return code;
        }
    }
}
