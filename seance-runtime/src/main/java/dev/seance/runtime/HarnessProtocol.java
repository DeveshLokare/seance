package dev.seance.runtime;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Child-side codec of the harness protocol between the verifier and a {@link BatchHarness} child. Uses only
 * {@code java.*}. The parent-side copy is {@code HarnessFrames} in seance-core.
 *
 * <p>A frame is a 1-byte type, a 4-byte big-endian signed payload length and the payload. Types: {@code 'H'}
 * Ready (child to parent), {@code 'I'} Input (parent to child), {@code 'R'} Result (child to parent).
 */
public final class HarnessProtocol {

    public static final byte READY = 'H';
    public static final byte INPUT = 'I';
    public static final byte RESULT = 'R';

    public static final int KIND_COMPLETED = 0;
    public static final int KIND_CRASHED = 1;
    public static final int KIND_OUTPUT_LIMIT = 2;
    public static final int KIND_TIMEOUT = 3;

    /** Result flag bit 0: the child exits after this frame. */
    public static final int FLAG_EXIT_AFTER = 1;

    public static final int OUTPUT_CAP = 64 * 1024;
    public static final int MAX_DIAGNOSTIC = 1024;
    public static final int MAX_INPUT = 16 * 1024 * 1024;
    /** kind + flags + stdout length (4) + diagnostic length (2). */
    public static final int RESULT_HEADER = 8;
    public static final int MAX_RESULT = RESULT_HEADER + OUTPUT_CAP + MAX_DIAGNOSTIC;

    private static final byte[] READY_PAYLOAD = readyPayload();

    private HarnessProtocol() {
    }

    /** A malformed or truncated frame. */
    public static final class ProtocolException extends IOException {
        private static final long serialVersionUID = 1L;

        public ProtocolException(String message) {
            super(message);
        }
    }

    /** One decoded Result frame. */
    public record Result(int kind, int flags, byte[] stdout, String diagnostic) {
        public boolean exitAfter() {
            return (flags & FLAG_EXIT_AFTER) != 0;
        }
    }

    private static byte[] readyPayload() {
        byte[] magic = "SEANCE-HARNESS".getBytes(StandardCharsets.US_ASCII);
        byte[] payload = Arrays.copyOf(magic, magic.length + 1);
        payload[magic.length] = 1;
        return payload;
    }

    // ---- child side: write Ready and Result, read Input ----

    public static void writeReady(OutputStream out) throws IOException {
        writeFrame(out, READY, READY_PAYLOAD);
    }

    /**
     * Writes a Result frame. {@code length} bytes of {@code stdout} are sent (at most {@link #OUTPUT_CAP});
     * the diagnostic is cut to {@link #MAX_DIAGNOSTIC} UTF-8 bytes.
     */
    public static void writeResult(OutputStream out, int kind, int flags, byte[] stdout, int length,
                                   String diagnostic) throws IOException {
        if (length < 0 || length > OUTPUT_CAP || length > stdout.length) {
            throw new IllegalArgumentException("stdout length out of range: " + length);
        }
        byte[] diag = diagnostic.getBytes(StandardCharsets.UTF_8);
        if (diag.length > MAX_DIAGNOSTIC) {
            diag = Arrays.copyOf(diag, MAX_DIAGNOSTIC);
        }
        ByteArrayOutputStream payload = new ByteArrayOutputStream(RESULT_HEADER + length + diag.length);
        DataOutputStream data = new DataOutputStream(payload);
        data.writeByte(kind);
        data.writeByte(flags);
        data.writeInt(length);
        data.write(stdout, 0, length);
        data.writeShort(diag.length);
        data.write(diag);
        writeFrame(out, RESULT, payload.toByteArray());
    }

    /** Reads an Input frame; {@code null} at a clean end of file (EOF exactly at a frame boundary). */
    public static byte[] readInput(InputStream in) throws IOException {
        Frame frame = readFrame(in, INPUT);
        return frame == null ? null : frame.payload;
    }

    // ---- test helpers: the other direction ----

    public static void writeInput(OutputStream out, byte[] stdin) throws IOException {
        writeFrame(out, INPUT, stdin);
    }

    /** Reads and validates a Ready frame; false at a clean end of file. */
    public static boolean readReady(InputStream in) throws IOException {
        Frame frame = readFrame(in, READY);
        return frame != null;
    }

    /** Reads a Result frame; {@code null} at a clean end of file. */
    public static Result readResult(InputStream in) throws IOException {
        Frame frame = readFrame(in, RESULT);
        return frame == null ? null : parseResult(frame.payload);
    }

    // ---- shared framing ----

    private record Frame(byte type, byte[] payload) {
    }

    private static void writeFrame(OutputStream out, byte type, byte[] payload) throws IOException {
        DataOutputStream data = new DataOutputStream(out);
        data.writeByte(type);
        data.writeInt(payload.length);
        data.write(payload);
        data.flush();
    }

    private static int limit(byte type) {
        return switch (type) {
            case READY -> READY_PAYLOAD.length;
            case INPUT -> MAX_INPUT;
            default -> MAX_RESULT;
        };
    }

    private static Frame readFrame(InputStream in, byte expectedType) throws IOException {
        int first = in.read();
        if (first < 0) {
            return null;
        }
        byte type = (byte) first;
        if (type != READY && type != INPUT && type != RESULT) {
            throw new ProtocolException("unknown frame type " + first);
        }
        if (type != expectedType) {
            throw new ProtocolException("frame type '" + (char) type + "' is not expected in this direction");
        }
        DataInputStream data = new DataInputStream(in);
        int length;
        try {
            length = data.readInt();
        } catch (EOFException e) {
            throw new ProtocolException("truncated frame header");
        }
        if (length < 0) {
            throw new ProtocolException("negative frame length " + length);
        }
        if (length > limit(type)) {
            throw new ProtocolException("frame length " + length + " is above the limit " + limit(type));
        }
        if (type == READY && length != READY_PAYLOAD.length) {
            throw new ProtocolException("Ready frame length " + length + " is not " + READY_PAYLOAD.length);
        }
        byte[] payload = new byte[length];
        try {
            data.readFully(payload);
        } catch (EOFException e) {
            throw new ProtocolException("truncated frame payload");
        }
        if (type == READY && !Arrays.equals(payload, READY_PAYLOAD)) {
            throw new ProtocolException("bad Ready magic or version");
        }
        return new Frame(type, payload);
    }

    private static Result parseResult(byte[] p) throws ProtocolException {
        if (p.length < RESULT_HEADER) {
            throw new ProtocolException("Result frame shorter than its header");
        }
        int kind = p[0] & 0xFF;
        if (kind > KIND_TIMEOUT) {
            throw new ProtocolException("unknown outcome kind " + kind);
        }
        int flags = p[1] & 0xFF;
        int stdoutLength = ((p[2] & 0xFF) << 24) | ((p[3] & 0xFF) << 16) | ((p[4] & 0xFF) << 8) | (p[5] & 0xFF);
        if (stdoutLength < 0 || stdoutLength > OUTPUT_CAP) {
            throw new ProtocolException("stdout length " + stdoutLength + " out of range");
        }
        int diagOffset = 6 + stdoutLength;
        if (diagOffset + 2 > p.length) {
            throw new ProtocolException("Result frame lengths do not add up");
        }
        int diagLength = ((p[diagOffset] & 0xFF) << 8) | (p[diagOffset + 1] & 0xFF);
        if (diagLength > MAX_DIAGNOSTIC || diagOffset + 2 + diagLength != p.length) {
            throw new ProtocolException("Result frame lengths do not add up");
        }
        byte[] stdout = Arrays.copyOfRange(p, 6, 6 + stdoutLength);
        String diagnostic = new String(p, diagOffset + 2, diagLength, StandardCharsets.UTF_8);
        return new Result(kind, flags, stdout, diagnostic);
    }
}
