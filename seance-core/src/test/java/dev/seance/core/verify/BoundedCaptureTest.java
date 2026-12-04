package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class BoundedCaptureTest {

    private final ExecutorService io = Executors.newCachedThreadPool();

    @AfterEach
    void shutDown() {
        io.shutdownNow();
    }

    private static byte[] data(int n) {
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) {
            b[i] = (byte) (i % 251);
        }
        return b;
    }

    @Test
    void exactlyTheCapIsNoOverflow() {
        AtomicInteger calls = new AtomicInteger();
        BoundedCapture c = BoundedCapture.start(new ByteArrayInputStream(data(65_536)), BoundedCapture.OUTPUT_CAP,
                io, calls::incrementAndGet);
        assertThat(c.awaitEnd(Duration.ofSeconds(5))).isTrue();
        assertThat(c.bytes()).hasSize(65_536);
        assertThat(c.overflowed()).isFalse();
        assertThat(calls).hasValue(0);
    }

    @Test
    void oneByteOverTheCapIsAnOverflow() {
        AtomicInteger calls = new AtomicInteger();
        byte[] in = data(65_537);
        BoundedCapture c = BoundedCapture.start(new ByteArrayInputStream(in), BoundedCapture.OUTPUT_CAP, io,
                calls::incrementAndGet);
        assertThat(c.awaitEnd(Duration.ofSeconds(5))).isTrue();
        assertThat(c.overflowed()).isTrue();
        assertThat(c.bytes()).hasSize(65_536).isEqualTo(java.util.Arrays.copyOf(in, 65_536));
        assertThat(calls).hasValue(1);
    }

    @Test
    void callbackFiresOnceAndReadingContinuesToEof() {
        AtomicInteger calls = new AtomicInteger();
        BoundedCapture c = BoundedCapture.start(new ByteArrayInputStream(data(1_000_000)), 100, io,
                calls::incrementAndGet);
        assertThat(c.awaitEnd(Duration.ofSeconds(5))).isTrue();
        assertThat(c.bytes()).hasSize(100);
        assertThat(calls).hasValue(1);
    }

    @Test
    void smallInputIsKeptWhole() {
        BoundedCapture c = BoundedCapture.start(new ByteArrayInputStream(data(10)), 100, io, null);
        assertThat(c.awaitEnd(Duration.ofSeconds(5))).isTrue();
        assertThat(c.bytes()).isEqualTo(data(10));
        assertThat(c.overflowed()).isFalse();
    }
}