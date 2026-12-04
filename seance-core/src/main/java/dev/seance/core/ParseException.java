package dev.seance.core;

/** Malformed source, or a semantic error that is not an unsupported feature. */
public class ParseException extends SeanceException {

    private static final long serialVersionUID = 1L;

    public ParseException(String message, int line, int column) {
        super(message, line, column);
    }

    public ParseException(String message, int line, int column, Throwable cause) {
        super(message, line, column, cause);
    }
}
