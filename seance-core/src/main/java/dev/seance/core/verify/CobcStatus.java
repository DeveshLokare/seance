package dev.seance.core.verify;

import java.nio.file.Path;
import java.util.Optional;

/**
 * Whether GnuCOBOL 3.x can be used. {@code message} is the complete UNAVAILABLE report message, and empty
 * when cobc is available.
 */
public record CobcStatus(boolean available, Optional<Path> executable, Optional<String> version, String message) {

    static CobcStatus ok(Path executable, String version) {
        return new CobcStatus(true, Optional.of(executable), Optional.of(version), "");
    }

    static CobcStatus unavailable(String message) {
        return new CobcStatus(false, Optional.empty(), Optional.empty(), message);
    }
}