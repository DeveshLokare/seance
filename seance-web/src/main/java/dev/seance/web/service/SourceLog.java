package dev.seance.web.service;

import java.nio.charset.StandardCharsets;

/** How a submitted source appears in logs: a short hash and its length, never the text (Requirement 8.5). */
public final class SourceLog {

    private SourceLog() {
    }

    public static String describe(String source) {
        return "sha256=" + Hashes.sha256(source).substring(0, 12)
                + " bytes=" + source.getBytes(StandardCharsets.UTF_8).length;
    }
}
