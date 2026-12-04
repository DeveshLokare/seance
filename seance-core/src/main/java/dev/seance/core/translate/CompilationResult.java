package dev.seance.core.translate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * The outcome of compiling generated Java. The output directory is a fresh temporary directory (also
 * present after a failed compile); closing the result deletes it. {@link #close()} may be called twice.
 */
public record CompilationResult(boolean success, Path outputDirectory, List<CompilerDiagnostic> diagnostics)
        implements AutoCloseable {

    public CompilationResult {
        diagnostics = List.copyOf(diagnostics);
    }

    @Override
    public void close() {
        if (!Files.exists(outputDirectory)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(outputDirectory)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
