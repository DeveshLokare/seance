package dev.seance.core.verify;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** The outcome of one Run: its kind and the captured stdout bytes, held as ISO-8859-1 text (one char per byte). */
public record RunOutcome(OutcomeKind kind, String stdout) {

    public RunOutcome {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(stdout, "stdout");
    }

    public static RunOutcome of(OutcomeKind kind, byte[] stdoutBytes) {
        return new RunOutcome(kind, new String(stdoutBytes, StandardCharsets.ISO_8859_1));
    }

    public byte[] stdoutBytes() {
        return stdout.getBytes(StandardCharsets.ISO_8859_1);
    }
}