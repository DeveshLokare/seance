package dev.seance.core.verify;

/** The result of compiling one program for verification. */
public sealed interface Preparation {

    /** Compiled; run inputs through the session. */
    record Ready(RunSession session) implements Preparation {
    }

    /** The compiler rejected the program; {@code diagnostics} is at most 64 KB. */
    record Rejected(String message, String diagnostics) implements Preparation {
    }

    /**
     * The compiler itself crashed (an internal error, for example a segmentation fault), so GnuCOBOL gave no verdict
     * on the program. {@code diagnostics} is at most 64 KB.
     */
    record CompilerCrashed(String diagnostics) implements Preparation {
    }

    /** The compiler did not finish within the per-run timeout. */
    record TimedOut() implements Preparation {
    }

    /** The compiler is not available on this machine. */
    record Unavailable(String message) implements Preparation {
    }
}