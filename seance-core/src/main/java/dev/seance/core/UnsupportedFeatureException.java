package dev.seance.core;

/** The source uses a construct outside the Supported_Subset in cobol-semantics.md. */
public class UnsupportedFeatureException extends SeanceException {

    private static final long serialVersionUID = 1L;

    public UnsupportedFeatureException(String message, int line, int column) {
        super(message, line, column);
    }

    public UnsupportedFeatureException(String message, int line, int column, Throwable cause) {
        super(message, line, column, cause);
    }
}
