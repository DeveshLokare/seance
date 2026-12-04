package dev.seance.runtime;

/** Raised by a division with a zero divisor; generated code catches it at the statement. */
public final class SizeError extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public SizeError() {
        super(null, null, false, false);
    }
}
