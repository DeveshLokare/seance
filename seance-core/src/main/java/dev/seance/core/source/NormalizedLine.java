package dev.seance.core.source;

import java.util.Objects;

/**
 * The Code_Area text (columns 8-72) of one non-comment source line.
 * Offset {@code k} in {@link #code()} maps to original column {@code 8 + k}.
 */
public record NormalizedLine(String code, int originalLineNumber) {

    /** Original column of the first Code_Area character. */
    public static final int FIRST_CODE_COLUMN = 8;

    public NormalizedLine {
        Objects.requireNonNull(code, "code");
        if (originalLineNumber < 1) {
            throw new IllegalArgumentException("originalLineNumber must be >= 1");
        }
    }

    /** Maps a 0-based offset in {@link #code()} to its 1-based original column. */
    public int columnOf(int offset) {
        return FIRST_CODE_COLUMN + offset;
    }
}
