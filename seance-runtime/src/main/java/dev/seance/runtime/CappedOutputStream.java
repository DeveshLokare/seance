package dev.seance.runtime;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;

/**
 * In-memory stdout of one Run. Keeps at most {@code cap} bytes. The first byte beyond the cap sets
 * {@link #limitReached()} and throws, which ends the Run (the runtime wraps it in an unchecked exception).
 */
final class CappedOutputStream extends OutputStream {

    private final byte[] buffer;
    private int size;
    private boolean limitReached;

    CappedOutputStream(int cap) {
        this.buffer = new byte[cap];
    }

    @Override
    public void write(int b) throws IOException {
        write(new byte[] {(byte) b}, 0, 1);
    }

    @Override
    public void write(byte[] bytes, int offset, int length) throws IOException {
        int keep = Math.min(length, buffer.length - size);
        System.arraycopy(bytes, offset, buffer, size, keep);
        size += keep;
        if (keep < length) {
            limitReached = true;
            throw new IOException("output limit");
        }
    }

    boolean limitReached() {
        return limitReached;
    }

    int size() {
        return size;
    }

    byte[] bytes() {
        return buffer;
    }

    byte[] copy() {
        return Arrays.copyOf(buffer, size);
    }
}
