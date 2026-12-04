package dev.seance.core.verify;

import java.io.IOException;

/** A malformed, truncated or oversized frame from a Batch_Child. */
final class ProtocolException extends IOException {

    private static final long serialVersionUID = 1L;

    ProtocolException(String message) {
        super(message);
    }
}