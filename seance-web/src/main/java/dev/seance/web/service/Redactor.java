package dev.seance.web.service;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Replaces the server's temporary directory in compiler output with {@code <work>} (Requirement 8.3). */
public final class Redactor {

    private final List<String> paths;

    public Redactor(Path workDir) {
        Set<String> found = new LinkedHashSet<>();
        Path absolute = workDir.toAbsolutePath().normalize();
        found.add(strip(absolute.toString()));
        try {
            found.add(strip(absolute.toRealPath().toString()));
        } catch (IOException | SecurityException e) {
            // A missing directory has no real path; the absolute one is enough.
        }
        List<String> sorted = new ArrayList<>();
        for (String p : found) {
            if (p.length() > 1) {
                sorted.add(p);
                sorted.add(p.replace('\\', '/'));
            }
        }
        sorted.sort(Comparator.comparingInt(String::length).reversed());
        this.paths = List.copyOf(new LinkedHashSet<>(sorted));
    }

    /** A redactor for {@code java.io.tmpdir}, where verification creates its directories. */
    public static Redactor forTempDir() {
        return new Redactor(Path.of(System.getProperty("java.io.tmpdir")));
    }

    public String redact(String text) {
        if (text == null) {
            return null;
        }
        String out = text;
        for (String p : paths) {
            out = out.replace(p, "<work>");
        }
        return out;
    }

    private static String strip(String p) {
        while (p.length() > 1 && (p.endsWith("/") || p.endsWith("\\"))) {
            p = p.substring(0, p.length() - 1);
        }
        return p;
    }
}
