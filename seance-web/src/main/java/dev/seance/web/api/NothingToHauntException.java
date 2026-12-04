package dev.seance.web.api;

/** The translation has no mutation site, so there is nothing to haunt; HTTP 422 with line and column 0. */
public class NothingToHauntException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public static final String MESSAGE = "This program has nothing for the spirits to haunt: "
            + "no arithmetic, decimal literal, or comparison";

    public NothingToHauntException() {
        super(MESSAGE);
    }
}
