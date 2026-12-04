package dev.seance.core;

/** A validated program that the translator cannot turn into compilable Java, or an internal translator error. */
public class TranslationException extends SeanceException {

    private static final long serialVersionUID = 1L;

    public TranslationException(String message, int line, int column) {
        super(message, line, column);
    }

    public TranslationException(String message, int line, int column, Throwable cause) {
        super(message, line, column, cause);
    }
}
