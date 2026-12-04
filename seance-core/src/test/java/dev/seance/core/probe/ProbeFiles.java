package dev.seance.core.probe;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import dev.seance.core.RepoPaths;

/** Test helper: the GnuCOBOL probes in {@code verification/}. */
public final class ProbeFiles {

    /** Probes whose output differs between the Linux build and the local Windows build of cobc. */
    public static final Set<String> VERSION_DEPENDENT = Set.of("T9-accept-crlf", "N19c-accept-truncation");

    /** The single line recorded for a probe that cobc rejects. */
    public static final String COMPILE_ERROR = "COMPILE ERROR";

    private ProbeFiles() {
    }

    public static Path directory() {
        return RepoPaths.root().resolve("verification");
    }

    public static List<Path> cblFiles() {
        try (Stream<Path> files = Files.list(directory())) {
            return files.filter(p -> p.getFileName().toString().endsWith(".cbl")).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static String name(Path cbl) {
        String file = cbl.getFileName().toString();
        return file.substring(0, file.length() - ".cbl".length());
    }

    public static byte[] input(Path cbl) {
        return readOrEmpty(sibling(cbl, ".in"));
    }

    /** The recorded output, decoded as ISO-8859-1 so every byte is one character. */
    public static byte[] expected(Path cbl) {
        return readOrEmpty(sibling(cbl, ".expected"));
    }

    public static boolean expectsCompileError(Path cbl) {
        return new String(expected(cbl), StandardCharsets.ISO_8859_1).strip().equals(COMPILE_ERROR);
    }

    private static Path sibling(Path cbl, String extension) {
        return cbl.resolveSibling(name(cbl) + extension);
    }

    private static byte[] readOrEmpty(Path p) {
        try {
            return Files.isRegularFile(p) ? Files.readAllBytes(p) : new byte[0];
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
