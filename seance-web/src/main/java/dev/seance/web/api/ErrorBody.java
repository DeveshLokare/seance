package dev.seance.web.api;

/**
 * The body of every API response with status 400 or above. {@code line} and {@code column} are 1-based
 * COBOL source positions for a SeanceException and 0 otherwise.
 */
public record ErrorBody(String error, int line, int column) {

    public static ErrorBody of(String error) {
        return new ErrorBody(error, 0, 0);
    }
}
