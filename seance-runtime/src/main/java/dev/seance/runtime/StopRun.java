package dev.seance.runtime;

/**
 * Thrown by {@code STOP RUN} and {@code GOBACK}. It has no message and no stack trace, so it is cheap
 * to throw; the generated {@code main} catches it and returns normally.
 */
public final class StopRun extends RuntimeException {

    private static final long serialVersionUID = 1L;
    private static final StopRun INSTANCE = new StopRun();

    private StopRun() {
        super(null, null, false, false);
    }

    /**
     * Throws the shared instance. It is a method, not a {@code throw} statement in generated code, so
     * javac treats the statements after it as reachable and they still compile.
     */
    public static void raise() {
        throw INSTANCE;
    }
}
