package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

class HarnessFramesTest {

    private static ByteArrayInputStream in(String hex) {
        return new ByteArrayInputStream(HexFormat.of().parseHex(hex.replace(" ", "")));
    }

    private static String hexOf(ByteArrayOutputStream out) {
        return HexFormat.of().formatHex(out.toByteArray());
    }

    @Test
    void readyGoldenBytes() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        HarnessFrames.writeReady(out);
        assertThat(hexOf(out)).isEqualTo("480000000f" + HexFormat.of().formatHex("SEANCE-HARNESS".getBytes()) + "01");
        assertThat(HarnessFrames.read(new ByteArrayInputStream(out.toByteArray())))
                .isInstanceOf(HarnessFrames.Ready.class);
    }

    @Test
    void inputGoldenBytes() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        HarnessFrames.writeInput(out, TestInput.of("AB"));
        // payload "AB\n"
        assertThat(hexOf(out)).isEqualTo("4900000003" + "41420a");
        assertThat(HarnessFrames.readInput(new ByteArrayInputStream(out.toByteArray()))).isEqualTo(TestInput.of("AB"));
    }

    @Test
    void resultGoldenBytesMatchTheChildCodec() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        HarnessFrames.writeResult(out, OutcomeKind.COMPLETED, false, "hi".getBytes(), "");
        assertThat(hexOf(out)).isEqualTo("520000000a" + "0000" + "00000002" + "6869" + "0000");

        out.reset();
        HarnessFrames.writeResult(out, OutcomeKind.CRASHED, true, new byte[0], "E");
        assertThat(hexOf(out)).isEqualTo("5200000009" + "0101" + "00000000" + "0001" + "45");
        HarnessFrames.Result r = (HarnessFrames.Result) HarnessFrames.read(new ByteArrayInputStream(out.toByteArray()));
        assertThat(r.kind()).isEqualTo(OutcomeKind.CRASHED);
        assertThat(r.exitAfter()).isTrue();
        assertThat(r.diagnostic()).isEqualTo("E");
    }

    @Test
    void anyBytesSurviveInAFrame() throws IOException {
        byte[] tricky = "R\n\r\0\0\0\u0005H".getBytes(StandardCharsets.ISO_8859_1);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        HarnessFrames.writeResult(out, OutcomeKind.OUTPUT_LIMIT, false, tricky, "x");
        HarnessFrames.Result r = (HarnessFrames.Result) HarnessFrames.read(new ByteArrayInputStream(out.toByteArray()));
        assertThat(r.stdout()).isEqualTo(tricky);
        assertThat(r.kind()).isEqualTo(OutcomeKind.OUTPUT_LIMIT);
    }

    @Test
    void endOfFileAtABoundaryIsEof() throws IOException {
        assertThat(HarnessFrames.read(new ByteArrayInputStream(new byte[0]))).isInstanceOf(HarnessFrames.Eof.class);
    }

    private static void assertMalformed(String hex) {
        assertThatThrownBy(() -> HarnessFrames.read(in(hex))).as(hex).isInstanceOf(ProtocolException.class);
    }

    @Test
    void malformedFrames() {
        assertMalformed("52");                                          // header cut after the type
        assertMalformed("52 0000");                                     // header cut inside the length
        assertMalformed("52 00000009 0000");                            // payload truncated
        assertMalformed("58 00000000");                                 // unknown type
        assertMalformed("49 00000000");                                 // Input is the wrong direction
        assertMalformed("52 ffffffff");                                 // negative length
        assertMalformed("52 00010409");                                 // above the Result limit
        assertMalformed("52 00000007 00000000000000");                  // shorter than the header
        assertMalformed("52 00000008 0400 00000000 0000");              // unknown kind
        assertMalformed("52 00000008 0000 00000005 0000");              // stdout longer than the frame
        assertMalformed("52 00000009 0000 00000000 0000 41");           // trailing byte
        assertMalformed("52 00000008 0000 00000000 0003");              // diagnostic longer than the frame
        assertMalformed("52 00000008 0000 ffffffff 0000");              // negative stdout length
        assertMalformed("48 00000001 01");                              // Ready of the wrong size
        String magic = HexFormat.of().formatHex("SEANCE-HARNESS".getBytes());
        assertMalformed("48 0000000f " + magic + "02");                 // wrong version
        assertMalformed("48 0000000f " + magic.replace("53", "54") + "01"); // wrong magic
    }
}