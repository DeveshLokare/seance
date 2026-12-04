package dev.seance.web.api;

/** A request whose JSON body has a missing or invalid field; HTTP 400 with the message. */
public class BadRequestException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public BadRequestException(String message) {
        super(message);
    }
}
