package dev.seance.core.verify;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** Pure PATH lookup for cobc; starts no process. */
final class CobcLookup {

    static final String BATCH_WRAPPER_MESSAGE =
            "cobc must be an executable (cobc.exe); batch wrappers are not supported. "
                    + "Use scripts/test-in-docker instead.";

    sealed interface Result permits Found, BatchWrapper, NotFound {
    }

    /** A file named cobc or cobc.exe. */
    record Found(Path executable) implements Result {
    }

    /** A file named cobc.bat or cobc.cmd. */
    record BatchWrapper(Path file) implements Result {
    }

    record NotFound() implements Result {
    }

    private CobcLookup() {
    }

    static boolean isWindows(String osName) {
        return osName != null && osName.toLowerCase(Locale.ROOT).contains("win");
    }

    /**
     * Looks directory by directory in PATH order. Within a directory the candidates are checked in this order:
     * {@code cobc} on Linux; {@code cobc.exe, cobc, cobc.bat, cobc.cmd} on Windows. The first regular file found
     * decides; a batch wrapper is not skipped to search later directories.
     */
    static Result find(String lookupPath, String osName) {
        if (lookupPath == null || lookupPath.isBlank()) {
            return new NotFound();
        }
        boolean windows = isWindows(osName);
        List<String> names = windows ? List.of("cobc.exe", "cobc", "cobc.bat", "cobc.cmd") : List.of("cobc");
        for (String entry : lookupPath.split(File.pathSeparator)) {
            String dirText = entry.trim();
            if (dirText.isEmpty()) {
                continue;
            }
            for (String name : names) {
                Path candidate;
                try {
                    candidate = Path.of(dirText, name);
                } catch (InvalidPathException malformed) {
                    break;
                }
                if (Files.isRegularFile(candidate) && (windows || Files.isExecutable(candidate))) {
                    if (name.equals("cobc.bat") || name.equals("cobc.cmd")) {
                        return new BatchWrapper(candidate);
                    }
                    return new Found(candidate.toAbsolutePath());
                }
            }
        }
        return new NotFound();
    }
}