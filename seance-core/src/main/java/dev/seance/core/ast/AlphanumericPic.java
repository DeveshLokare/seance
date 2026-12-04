package dev.seance.core.ast;

/** {@code PIC X(length)}. */
public record AlphanumericPic(int length) implements TypedPic {

    public AlphanumericPic {
        if (length < 1) {
            throw new IllegalArgumentException("length must be >= 1");
        }
    }
}
