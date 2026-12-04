package dev.seance.core.verify;

/** A runner cannot run programs at all (for example the Java harness will not start). Not a program outcome. */
public final class HarnessUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public HarnessUnavailableException(String message) {
        super(message);
    }

    public HarnessUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}