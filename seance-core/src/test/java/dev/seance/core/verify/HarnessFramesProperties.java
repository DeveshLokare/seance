package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.seance.runtime.HarnessProtocol;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * Feature: equivalence-checker. The two frame codecs (child side in seance-runtime, parent side in seance-core)
 * agree with each other and reject every malformed frame.
 */
class HarnessFramesProperties {

    private static final int OUTPUT_CAP = 64 * 1024;

    // ---- generators ----

    @Provide
    Arbitrary<TestInput> testInputs() {
        // ISO-8859-1 lines without \n: empty lines, \r, NUL and text that looks like a frame header.
        Arbitrary<String> line = Arbitraries.oneOf(
                Arbitraries.just(""),
                Arbitraries.strings().withCharRange('\u0000', '\u0009').ofMaxLength(5),
                Arbitraries.strings().withCharRange('\u000b', '\u00ff').ofMaxLength(40),
                Arbitraries.of("R\u0000\u0000\u0000\u0005", "H", "I\u0000\u0000\u0000\u0001x", "\r", "\r\r", "SEANCE-HARNESS"));
        return line.list().ofMaxSize(30).map(TestInput::new);
    }

    @Provide
    Arbitrary<byte[]> stdoutBytes() {
        Arbitrary<Integer> size = Arbitraries.frequencyOf(
                net.jqwik.api.Tuple.of(1, Arbitraries.just(0)),
                net.jqwik.api.Tuple.of(1, Arbitraries.just(OUTPUT_CAP)),
                net.jqwik.api.Tuple.of(8, Arbitraries.integers().between(1, 300)),
                net.jqwik.api.Tuple.of(2, Arbitraries.integers().between(301, OUTPUT_CAP)));
        return Combinators.combine(size, Arbitraries.longs()).as((n, seed) -> {
            byte[] bytes = new byte[n];
            new Random(seed).nextBytes(bytes);
            return bytes;
        });
    }

    @Provide
    Arbitrary<String> diagnostics() {
        // At most 200 chars of at most 4 UTF-8 bytes each stays under the 1,024-byte limit.
        return Arbitraries.strings().ofMaxLength(200);
    }

    private static int code(OutcomeKind kind) {
        return switch (kind) {
            case COMPLETED -> HarnessProtocol.KIND_COMPLETED;
            case CRASHED -> HarnessProtocol.KIND_CRASHED;
            case OUTPUT_LIMIT -> HarnessProtocol.KIND_OUTPUT_LIMIT;
            case TIMEOUT -> HarnessProtocol.KIND_TIMEOUT;
        };
    }

    private static ByteArrayInputStream in(ByteArrayOutputStream out) {
        return new ByteArrayInputStream(out.toByteArray());
    }

    // ---- Property 14: frames round-trip across both codecs ----

    /** Feature: equivalence-checker, Property 14: Frames round-trip across both codecs (Input, parent to child). */
    @Property(tries = 100)
    void inputFramesRoundTripAcrossBothCodecs(@ForAll("testInputs") TestInput input) throws IOException {
        // core encoder, runtime decoder
        ByteArrayOutputStream a = new ByteArrayOutputStream();
        HarnessFrames.writeInput(a, input);
        byte[] decoded = HarnessProtocol.readInput(in(a));
        assertThat(TestInput.fromStdinBytes(decoded)).isEqualTo(input);

        // runtime encoder, core decoder
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        HarnessProtocol.writeInput(b, input.stdinBytes());
        assertThat(HarnessFrames.readInput(in(b))).isEqualTo(input);

        // both encoders write the same bytes
        assertThat(a.toByteArray()).isEqualTo(b.toByteArray());
    }

    /** Feature: equivalence-checker, Property 14: Frames round-trip across both codecs (Result, child to parent). */
    @Property(tries = 100)
    void resultFramesRoundTripAcrossBothCodecs(@ForAll OutcomeKind kind, @ForAll boolean exitAfter,
                                               @ForAll("stdoutBytes") byte[] stdout,
                                               @ForAll("diagnostics") String diagnostic) throws IOException {
        // runtime encoder, core decoder
        ByteArrayOutputStream a = new ByteArrayOutputStream();
        HarnessProtocol.writeResult(a, code(kind), exitAfter ? HarnessProtocol.FLAG_EXIT_AFTER : 0, stdout,
                stdout.length, diagnostic);
        HarnessFrames.Result fromCore = (HarnessFrames.Result) HarnessFrames.read(in(a));
        assertThat(fromCore.kind()).isEqualTo(kind);
        assertThat(fromCore.exitAfter()).isEqualTo(exitAfter);
        assertThat(fromCore.stdout()).isEqualTo(stdout);
        assertThat(fromCore.diagnostic()).isEqualTo(diagnostic);

        // core encoder, runtime decoder
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        HarnessFrames.writeResult(b, kind, exitAfter, stdout, diagnostic);
        HarnessProtocol.Result fromRuntime = HarnessProtocol.readResult(in(b));
        assertThat(fromRuntime.kind()).isEqualTo(code(kind));
        assertThat(fromRuntime.exitAfter()).isEqualTo(exitAfter);
        assertThat(fromRuntime.stdout()).isEqualTo(stdout);
        assertThat(fromRuntime.diagnostic()).isEqualTo(diagnostic);

        assertThat(a.toByteArray()).isEqualTo(b.toByteArray());
    }

    /** Feature: equivalence-checker, Property 14: Frames round-trip within each codec, in both directions. */
    @Property(tries = 100)
    void framesRoundTripWithinEachCodec(@ForAll("testInputs") TestInput input, @ForAll OutcomeKind kind,
                                        @ForAll("stdoutBytes") byte[] stdout) throws IOException {
        ByteArrayOutputStream core = new ByteArrayOutputStream();
        HarnessFrames.writeReady(core);
        HarnessFrames.writeResult(core, kind, false, stdout, "x");
        ByteArrayInputStream coreIn = in(core);
        assertThat(HarnessFrames.read(coreIn)).isInstanceOf(HarnessFrames.Ready.class);
        assertThat(((HarnessFrames.Result) HarnessFrames.read(coreIn)).stdout()).isEqualTo(stdout);
        assertThat(HarnessFrames.read(coreIn)).isInstanceOf(HarnessFrames.Eof.class);

        ByteArrayOutputStream runtime = new ByteArrayOutputStream();
        HarnessProtocol.writeReady(runtime);
        HarnessProtocol.writeResult(runtime, code(kind), 0, stdout, stdout.length, "x");
        HarnessProtocol.writeInput(runtime, input.stdinBytes());
        ByteArrayInputStream runtimeIn = in(runtime);
        assertThat(HarnessProtocol.readReady(runtimeIn)).isTrue();
        assertThat(HarnessProtocol.readResult(runtimeIn).stdout()).isEqualTo(stdout);
        assertThat(TestInput.fromStdinBytes(HarnessProtocol.readInput(runtimeIn))).isEqualTo(input);
        assertThat(HarnessProtocol.readInput(runtimeIn)).isNull();
    }

    // ---- Property 15: malformed frames are rejected ----

    /** One valid frame of each type, as bytes, with the reader that expects it in each codec. */
    private record Sample(String name, byte[] bytes) {
    }

    private static List<Sample> validFrames(TestInput input, OutcomeKind kind, byte[] stdout) throws IOException {
        List<Sample> samples = new ArrayList<>();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        HarnessFrames.writeReady(o);
        samples.add(new Sample("ready", o.toByteArray()));
        o.reset();
        HarnessFrames.writeInput(o, input);
        samples.add(new Sample("input", o.toByteArray()));
        o.reset();
        HarnessFrames.writeResult(o, kind, false, stdout, "diag");
        samples.add(new Sample("result", o.toByteArray()));
        return samples;
    }

    /** Both codecs, on the same bytes, for the direction the frame belongs to. */
    private static void decodeWithBoth(Sample sample, byte[] bytes) throws IOException {
        ByteArrayInputStream core = new ByteArrayInputStream(bytes);
        ByteArrayInputStream runtime = new ByteArrayInputStream(bytes);
        switch (sample.name()) {
            case "input" -> {
                HarnessFrames.readInput(core);
                HarnessProtocol.readInput(runtime);
            }
            case "ready" -> {
                HarnessFrames.read(core);
                HarnessProtocol.readReady(runtime);
            }
            default -> {
                HarnessFrames.read(core);
                HarnessProtocol.readResult(runtime);
            }
        }
    }

    private static void assertBothReject(Sample sample, byte[] bytes) {
        assertThatThrownBy(() -> {
            ByteArrayInputStream core = new ByteArrayInputStream(bytes);
            if (sample.name().equals("input")) {
                HarnessFrames.readInput(core);
            } else {
                HarnessFrames.read(core);
            }
        }).as("core decoder, " + sample.name()).isInstanceOf(ProtocolException.class);
        assertThatThrownBy(() -> {
            ByteArrayInputStream runtime = new ByteArrayInputStream(bytes);
            switch (sample.name()) {
                case "input" -> HarnessProtocol.readInput(runtime);
                case "ready" -> HarnessProtocol.readReady(runtime);
                default -> HarnessProtocol.readResult(runtime);
            }
        }).as("runtime decoder, " + sample.name()).isInstanceOf(HarnessProtocol.ProtocolException.class);
    }

    /** Feature: equivalence-checker, Property 15: Malformed frames are rejected (cuts). */
    @Property(tries = 100)
    void everyCutInsideAFrameIsRejectedAndACutAtTheBoundaryIsClean(@ForAll("testInputs") TestInput input,
                                                                   @ForAll OutcomeKind kind,
                                                                   @ForAll("stdoutBytes") byte[] stdout,
                                                                   @ForAll long cutSeed) throws IOException {
        for (Sample sample : validFrames(input, kind, stdout)) {
            int length = sample.bytes().length;
            int cut = length == 1 ? 0 : 1 + (int) Math.floorMod(cutSeed, (long) (length - 1));
            assertBothReject(sample, Arrays.copyOf(sample.bytes(), cut));
            // Cut at the boundary: nothing at all is a clean end, and the whole frame decodes.
            decodeWithBoth(sample, sample.bytes());
        }
        assertThat(HarnessFrames.read(new ByteArrayInputStream(new byte[0]))).isInstanceOf(HarnessFrames.Eof.class);
        assertThat(HarnessProtocol.readInput(new ByteArrayInputStream(new byte[0]))).isNull();
        assertThat(HarnessProtocol.readResult(new ByteArrayInputStream(new byte[0]))).isNull();
    }

    /** Feature: equivalence-checker, Property 15: Malformed frames are rejected (type byte). */
    @Property(tries = 100)
    void anUnknownTypeByteIsRejected(@ForAll byte type, @ForAll("stdoutBytes") byte[] rest) {
        if (type == 'H' || type == 'I' || type == 'R') {
            return;
        }
        byte[] bytes = new byte[1 + Math.min(rest.length, 64)];
        bytes[0] = type;
        System.arraycopy(rest, 0, bytes, 1, bytes.length - 1);
        assertThatThrownBy(() -> HarnessFrames.read(new ByteArrayInputStream(bytes)))
                .isInstanceOf(ProtocolException.class);
        assertThatThrownBy(() -> HarnessProtocol.readInput(new ByteArrayInputStream(bytes)))
                .isInstanceOf(HarnessProtocol.ProtocolException.class);
        assertThatThrownBy(() -> HarnessProtocol.readResult(new ByteArrayInputStream(bytes)))
                .isInstanceOf(HarnessProtocol.ProtocolException.class);
    }

    /** Feature: equivalence-checker, Property 15: Malformed frames are rejected (length). */
    @Property(tries = 100)
    void negativeAndOverLimitLengthsAreRejected(@ForAll boolean negative, @ForAll long raw) throws IOException {
        // Result frames: the limit is 66,568. Input frames: 16 MiB.
        int resultLength = negative ? -1 - (int) Math.floorMod(raw, (long) Integer.MAX_VALUE)
                : 66_569 + (int) Math.floorMod(raw, (long) (Integer.MAX_VALUE - 66_569));
        int inputLength = negative ? resultLength
                : 16 * 1024 * 1024 + 1 + (int) Math.floorMod(raw, (long) (Integer.MAX_VALUE - 16 * 1024 * 1024 - 1));
        byte[] result = header('R', resultLength);
        byte[] input = header('I', inputLength);
        assertThatThrownBy(() -> HarnessFrames.read(new ByteArrayInputStream(result)))
                .isInstanceOf(ProtocolException.class);
        assertThatThrownBy(() -> HarnessProtocol.readResult(new ByteArrayInputStream(result)))
                .isInstanceOf(HarnessProtocol.ProtocolException.class);
        assertThatThrownBy(() -> HarnessFrames.readInput(new ByteArrayInputStream(input)))
                .isInstanceOf(ProtocolException.class);
        assertThatThrownBy(() -> HarnessProtocol.readInput(new ByteArrayInputStream(input)))
                .isInstanceOf(HarnessProtocol.ProtocolException.class);
    }

    private static byte[] header(char type, int length) {
        return new byte[] {(byte) type, (byte) (length >>> 24), (byte) (length >>> 16), (byte) (length >>> 8),
            (byte) length};
    }
}
