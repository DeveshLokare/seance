package dev.seance.core.verify;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Reads a stream on an I/O thread and keeps at most {@code cap} bytes. A byte beyond {@code cap} sets
 * {@link #overflowed()} and calls {@code onOverflow} once. Reading continues until EOF and the excess is
 * discarded, so a child that is being killed never blocks on a full pipe.
 */
final class BoundedCapture {

    /** The 64 KB cap from tech.md, applied to stdout and stderr separately. */
    static final int OUTPUT_CAP = 64 * 1024;

    private static final int CHUNK = 8 * 1024;

    private final byte[] buffer;
    private final Runnable onOverflow;
    private final Object lock = new Object();
    private int size;
    private boolean overflowed;
    private Future<?> reader;

    private BoundedCapture(int cap, Runnable onOverflow) {
        this.buffer = new byte[cap];
        this.onOverflow = onOverflow;
    }

    static BoundedCapture start(InputStream in, int cap, ExecutorService io, Runnable onOverflow) {
        BoundedCapture capture = new BoundedCapture(cap, onOverflow == null ? () -> { } : onOverflow);
        capture.reader = io.submit(() -> capture.readAll(in));
        return capture;
    }

    private void readAll(InputStream in) {
        byte[] chunk = new byte[CHUNK];
        try (in) {
            int n;
            while ((n = in.read(chunk)) >= 0) {
                accept(chunk, n);
            }
        } catch (IOException ignored) {
            // The stream closed because the process ended or was killed; whatever was read is kept.
        }
    }

    private void accept(byte[] chunk, int n) {
        boolean first = false;
        synchronized (lock) {
            int room = buffer.length - size;
            int keep = Math.min(room, n);
            System.arraycopy(chunk, 0, buffer, size, keep);
            size += keep;
            if (keep < n && !overflowed) {
                overflowed = true;
                first = true;
            }
        }
        if (first) {
            try {
                onOverflow.run();
            } catch (RuntimeException ignored) {
                // The callback only kills a process; a failure must not stop the drain.
            }
        }
    }

    /** The first at most {@code cap} bytes read so far. */
    byte[] bytes() {
        synchronized (lock) {
            return Arrays.copyOf(buffer, size);
        }
    }

    boolean overflowed() {
        synchronized (lock) {
            return overflowed;
        }
    }

    /** Waits until the stream reached EOF; false when it did not within {@code d}. */
    boolean awaitEnd(Duration d) {
        try {
            reader.get(Math.max(0, d.toMillis()), TimeUnit.MILLISECONDS);
            return true;
        } catch (TimeoutException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException e) {
            return true;
        }
    }
}