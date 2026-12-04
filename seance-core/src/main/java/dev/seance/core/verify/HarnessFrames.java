package dev.seance.core.verify;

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
 * Parent-side codec of the harness protocol. It mirrors {@code dev.seance.runtime.HarnessProtocol}, which
 * seance-core cannot reference (the runtime is test scope only); a cross-codec property keeps both in step.
 *
 * <p>A frame is a 1-byte type, a 4-byte big-endian signed payload length and the payload. Types: {@code 'H'}
 * Ready and {@code 'R'} Result (child to parent), {@code 'I'} Input (parent to child).
 */
final class HarnessFrames {

    static final byte READY = 'H';
    static final byte INPUT = 'I';
    static final byte RESULT = 'R';
    static final int FLAG_EXIT_AFTER = 1;
    static final int OUTPUT_CAP = BoundedCapture.OUTPUT_CAP;
    static final int MAX_DIAGNOSTIC = 1024;
    static final int MAX_INPUT = 16 * 1024 * 1024;
    static final int RESULT_HEADER = 8;
    static final int MAX_RESULT = RESULT_HEADER + OUTPUT_CAP + MAX_DIAGNOSTIC;

    private static final byte[] READY_PAYLOAD = readyPayload();

    sealed interface Frame permits Ready, Result, Eof {
    }

    record Ready() implements Frame {
    }

    record Result(OutcomeKind kind, boolean exitAfter, byte[] stdout, String diagnostic) implements Frame {
    }

    /** End of file exactly at a frame boundary. */
    record Eof() implements Frame {
    }

    private HarnessFrames() {
    }

    private static byte[] readyPayload() {
        byte[] magic = "SEANCE-HARNESS".getBytes(StandardCharsets.US_ASCII);
        byte[] payload = Arrays.copyOf(magic, magic.length + 1);
        payload[magic.length] = 1;
        return payload;
    }

    private static int kindCode(OutcomeKind kind) {
        return switch (kind) {
            case COMPLETED -> 0;
            case CRASHED -> 1;
            case OUTPUT_LIMIT -> 2;
            case TIMEOUT -> 3;
        };
    }

    private static OutcomeKind kindOf(int code) throws ProtocolException {
        return switch (code) {
            case 0 -> OutcomeKind.COMPLETED;
            case 1 -> OutcomeKind.CRASHED;
            case 2 -> OutcomeKind.OUTPUT_LIMIT;
            case 3 -> OutcomeKind.TIMEOUT;
            default -> throw new ProtocolException("unknown outcome kind " + code);
        };
    }

    // ---- parent side ----

    static void writeInput(OutputStream out, TestInput input) throws IOException {
        writeFrame(out, INPUT, input.stdinBytes());
    }

    /** Reads the next frame from a Batch_Child: Ready, Result, or Eof at a frame boundary. */
    static Frame read(InputStream in) throws IOException {
        int first = in.read();
        if (first < 0) {
            return new Eof();
        }
        byte type = (byte) first;
        if (type != READY && type != RESULT) {
            throw new ProtocolException(type == INPUT
                    ? "frame type 'I' is not expected from a Batch_Child" : "unknown frame type " + first);
        }
        byte[] payload = readPayload(in, type);
        if (type == READY) {
            if (!Arrays.equals(payload, READY_PAYLOAD)) {
                throw new ProtocolException("bad Ready magic or version");
            }
            return new Ready();
        }
        return parseResult(payload);
    }

    // ---- test helpers: the child's side ----

    static void writeReady(OutputStream out) throws IOException {
        writeFrame(out, READY, READY_PAYLOAD);
    }

    static void writeResult(OutputStream out, OutcomeKind kind, boolean exitAfter, byte[] stdout, String diagnostic)
            throws IOException {
        if (stdout.length > OUTPUT_CAP) {
            throw new IllegalArgumentException("stdout above the cap: " + stdout.length);
        }
        byte[] diag = diagnostic.getBytes(StandardCharsets.UTF_8);
        if (diag.length > MAX_DIAGNOSTIC) {
            diag = Arrays.copyOf(diag, MAX_DIAGNOSTIC);
        }
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(payload);
        data.writeByte(kindCode(kind));
        data.writeByte(exitAfter ? FLAG_EXIT_AFTER : 0);
        data.writeInt(stdout.length);
        data.write(stdout);
        data.writeShort(diag.length);
        data.write(diag);
        writeFrame(out, RESULT, payload.toByteArray());
    }

    /** Reads an Input frame as the child would; {@code null} at a clean end of file. */
    static TestInput readInput(InputStream in) throws IOException {
        int first = in.read();
        if (first < 0) {
            return null;
        }
        if ((byte) first != INPUT) {
            throw new ProtocolException("frame type " + first + " is not expected in this direction");
        }
        return TestInput.fromStdinBytes(readPayload(in, INPUT));
    }

    // ---- shared ----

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

    private static byte[] readPayload(InputStream in, byte type) throws IOException {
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
        return payload;
    }

    private static Result parseResult(byte[] p) throws ProtocolException {
        if (p.length < RESULT_HEADER) {
            throw new ProtocolException("Result frame shorter than its header");
        }
        OutcomeKind kind = kindOf(p[0] & 0xFF);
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
        return new Result(kind, (flags & FLAG_EXIT_AFTER) != 0, Arrays.copyOfRange(p, 6, 6 + stdoutLength),
                new String(p, diagOffset + 2, diagLength, StandardCharsets.UTF_8));
    }
}