package dev.seance.web.api;

/** Both verification permits are taken (Verdict BUSY); HTTP 429 with {@code Retry-After: 5}. */
public class BusyException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public static final String MESSAGE =
            "S\u00e9ance is busy verifying other programs. Please try again in a few seconds.";

    public BusyException() {
        super(MESSAGE);
    }
}
