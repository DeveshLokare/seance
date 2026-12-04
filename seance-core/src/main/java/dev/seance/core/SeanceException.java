package dev.seance.core;

/** Base of every Séance error. Carries a 1-based source line and column. */
public class SeanceException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final int line;
    private final int column;

    public SeanceException(String message, int line, int column) {
        super(message);
        this.line = line;
        this.column = column;
    }

    public SeanceException(String message, int line, int column, Throwable cause) {
        super(message, cause);
        this.line = line;
        this.column = column;
    }

    public int line() {
        return line;
    }

    public int column() {
        return column;
    }
}
