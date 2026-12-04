package dev.seance.core;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Assumptions;

/** Test helper: skips {@code @Tag("cobc")} tests through a JUnit assumption when cobc is not on PATH. */
public final class CobcAvailability {

    private CobcAvailability() {
    }

    public static boolean isAvailable() {
        String path = System.getenv("PATH");
        if (path == null || path.isBlank()) {
            return false;
        }
        boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
        List<String> names = windows ? List.of("cobc.exe", "cobc.bat", "cobc.cmd", "cobc") : List.of("cobc");
        for (String dir : path.split(File.pathSeparator)) {
            if (dir.isBlank()) {
                continue;
            }
            for (String name : names) {
                try {
                    Path candidate = Path.of(dir.trim(), name);
                    if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                        return true;
                    }
                } catch (RuntimeException ignored) {
                    // Malformed PATH entry; skip it.
                }
            }
        }
        return false;
    }

    public static void assumeCobc() {
        Assumptions.assumeTrue(isAvailable(), "cobc is not on PATH; skipping cobc-tagged test");
    }
}
