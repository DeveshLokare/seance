package dev.seance.web.guard;

import java.io.IOException;

/**
 * Thrown by the limited request stream once more than 128 KB has been read. It is an {@code IOException} so
 * that it travels through the JSON reader; the exception handler looks for it in the cause chain.
 */
public class BodyTooLargeException extends IOException {
    private static final long serialVersionUID = 1L;

    public BodyTooLargeException() {
        super("Request body is larger than 128 KB");
    }
}
