package dev.seance.web.api;

import java.util.Locale;

/** The {@code source} value is larger than the Source_Limit; HTTP 413. */
public class SourceTooLargeException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final int bytes;

    public SourceTooLargeException(int bytes) {
        super(String.format(Locale.ROOT, "Source is %,d bytes; the limit is 50 KB (51,200 bytes)", bytes));
        this.bytes = bytes;
    }

    public int bytes() {
        return bytes;
    }
}
