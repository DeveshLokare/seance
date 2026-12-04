package dev.seance.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

class HarnessProtocolTest {

    private static byte[] hex(String s) {
        return HexFormat.of().parseHex(s.replace(" ", ""));
    }

    private static ByteArrayInputStream in(String hex) {
        return new ByteArrayInputStream(hex(hex));
    }

    private static String hexOf(ByteArrayOutputStream out) {
        return HexFormat.of().formatHex(out.toByteArray());
    }

    @Test
    void readyFrameGoldenBytes() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        HarnessProtocol.writeReady(out);
        assertThat(hexOf(out)).isEqualTo("480000000f" + HexFormat.of().formatHex("SEANCE-HARNESS".getBytes()) + "01");
        assertThat(HarnessProtocol.readReady(new ByteArrayInputStream(out.toByteArray()))).isTrue();
    }

    @Test
    void inputFrameGoldenBytes() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        HarnessProtocol.writeInput(out, "AB".getBytes(StandardCharsets.ISO_8859_1));
        assertThat(hexOf(out)).isEqualTo("49000000024142");
        assertThat(HarnessProtocol.readInput(in("49 00000002 4142"))).containsExactly('A', 'B');
    }

    @Test
    void resultFrameGoldenBytes() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        HarnessProtocol.writeResult(out, HarnessProtocol.KIND_COMPLETED, 0, "hi".getBytes(), 2, "");
        assertThat(hexOf(out)).isEqualTo("520000000a" + "0000" + "00000002" + "6869" + "0000");

        out.reset();
        HarnessProtocol.writeResult(out, HarnessProtocol.KIND_CRASHED, HarnessProtocol.FLAG_EXIT_AFTER, new byte[0], 0,
                "E");
        assertThat(hexOf(out)).isEqualTo("5200000009" + "0101" + "00000000" + "0001" + "45");
        HarnessProtocol.Result r = HarnessProtocol.readResult(new ByteArrayInputStream(out.toByteArray()));
        assertThat(r.kind()).isEqualTo(1);
        assertThat(r.exitAfter()).isTrue();
        assertThat(r.diagnostic()).isEqualTo("E");
    }

    @Test
    void anyBytesSurviveInAFrame() throws IOException {
        byte[] tricky = "R\n\r\0\0\0\u0005H".getBytes(StandardCharsets.ISO_8859_1);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        HarnessProtocol.writeResult(out, HarnessProtocol.KIND_OUTPUT_LIMIT, 0, tricky, tricky.length, "x");
        HarnessProtocol.Result r = HarnessProtocol.readResult(new ByteArrayInputStream(out.toByteArray()));
        assertThat(r.stdout()).isEqualTo(tricky);
        assertThat(r.kind()).isEqualTo(HarnessProtocol.KIND_OUTPUT_LIMIT);
    }

    @Test
    void endOfFileAtAFrameBoundaryIsClean() throws IOException {
        assertThat(HarnessProtocol.readInput(new ByteArrayInputStream(new byte[0]))).isNull();
        assertThat(HarnessProtocol.readResult(new ByteArrayInputStream(new byte[0]))).isNull();
    }

    private static void assertMalformedInput(String hex) {
        assertThatThrownBy(() -> HarnessProtocol.readInput(in(hex)))
                .as(hex).isInstanceOf(HarnessProtocol.ProtocolException.class);
    }

    private static void assertMalformedResult(String hex) {
        assertThatThrownBy(() -> HarnessProtocol.readResult(in(hex)))
                .as(hex).isInstanceOf(HarnessProtocol.ProtocolException.class);
    }

    @Test
    void malformedInputFrames() {
        assertMalformedInput("49");                    // header cut after the type
        assertMalformedInput("49 0000");               // header cut inside the length
        assertMalformedInput("49 00000005 4142");      // payload truncated
        assertMalformedInput("58 00000000");           // unknown type
        assertMalformedInput("52 00000000");           // Result is the wrong direction
        assertMalformedInput("48 0000000f");           // Ready is the wrong direction
        assertMalformedInput("49 ffffffff");           // negative length
        assertMalformedInput("49 01000001");           // 16 MiB + 1
    }

    @Test
    void malformedResultFrames() {
        assertMalformedResult("52 0000");
        assertMalformedResult("49 00000000");          // Input is the wrong direction
        assertMalformedResult("52 ffffffff");
        assertMalformedResult("52 00010409");          // length above the Result limit
        assertMalformedResult("52 00000007 00000000000000");           // shorter than the header
        assertMalformedResult("52 00000008 0400 00000000 0000");       // unknown kind 4
        assertMalformedResult("52 00000008 0000 00000005 0000");       // stdout length larger than the frame
        assertMalformedResult("52 00000009 0000 00000000 0000 41");    // trailing byte
        assertMalformedResult("52 00000008 0000 00000000 0003");       // diagnostic length larger than the frame
        assertMalformedResult("52 00000008 0000 ffffffff 0000");       // negative stdout length
    }

    @Test
    void malformedReadyFrames() {
        String magic = HexFormat.of().formatHex("SEANCE-HARNESS".getBytes());
        assertThatThrownBy(() -> HarnessProtocol.readReady(in("48 0000000f " + magic + "02")))
                .isInstanceOf(HarnessProtocol.ProtocolException.class);
        assertThatThrownBy(() -> HarnessProtocol.readReady(in("48 0000000f " + magic.replace("53", "54") + "01")))
                .isInstanceOf(HarnessProtocol.ProtocolException.class);
        assertThatThrownBy(() -> HarnessProtocol.readReady(in("48 00000001 01")))
                .isInstanceOf(HarnessProtocol.ProtocolException.class);
    }
}