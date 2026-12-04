package dev.seance.web.service;

import dev.seance.core.verify.Verifier;
import dev.seance.web.api.SourceTooLargeException;
import java.nio.charset.StandardCharsets;

/** The Source_Limit check: runs after {@code source} is read and before any core call. */
public final class SourceGuard {

    private SourceGuard() {
    }

    /** @throws SourceTooLargeException when the UTF-8 encoding of {@code source} exceeds 51,200 bytes */
    public static void check(String source) {
        int bytes = utf8Length(source);
        if (bytes > Verifier.MAX_SOURCE_BYTES) {
            throw new SourceTooLargeException(bytes);
        }
    }

    static int utf8Length(String source) {
        return source.getBytes(StandardCharsets.UTF_8).length;
    }
}
