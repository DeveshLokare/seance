package dev.seance.core;

import java.nio.file.Files;
import java.nio.file.Path;

/** Test helper locating the repository root (the directory holding the parent pom and seance-core/). */
public final class RepoPaths {

    private RepoPaths() {
    }

    public static Path root() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null) {
            if (Files.isRegularFile(dir.resolve("pom.xml")) && Files.isDirectory(dir.resolve("seance-core"))) {
                return dir;
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("Repository root not found from " + Path.of("").toAbsolutePath());
    }

    public static Path samples() {
        return root().resolve("samples");
    }
}
