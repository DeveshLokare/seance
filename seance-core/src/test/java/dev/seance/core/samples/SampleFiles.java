package dev.seance.core.samples;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import dev.seance.core.RepoPaths;

/** Locates and reads the bundled sample programs. */
public final class SampleFiles {

    public static final List<String> REQUIRED = List.of(
            "simple-interest", "compound-interest", "payroll", "grade-calculator", "savings-goal", "tax-calculator");

    private SampleFiles() {
    }

    public static List<Path> cblFiles() {
        try (Stream<Path> files = Files.list(RepoPaths.samples())) {
            return files.filter(p -> p.getFileName().toString().endsWith(".cbl")).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static String baseName(Path cbl) {
        String n = cbl.getFileName().toString();
        return n.substring(0, n.length() - ".cbl".length());
    }
}
