package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class TestInputTest {

    @Test
    void everyLineEndsWithLfOnly() {
        byte[] bytes = TestInput.of("A", "B").stdinBytes();
        assertThat(new String(bytes, StandardCharsets.ISO_8859_1)).isEqualTo("A\nB\n");
        for (byte b : bytes) {
            assertThat(b).isNotEqualTo((byte) '\r');
        }
    }

    @Test
    void emptyLinesAreKept() {
        TestInput input = TestInput.of("", "", "X");
        assertThat(input.stdinBytes()).hasSize(4);
        assertThat(TestInput.fromStdinBytes(input.stdinBytes())).isEqualTo(input);
    }

    @Test
    void highBytesRoundTrip() {
        StringBuilder sb = new StringBuilder();
        for (int c = 0x80; c <= 0xFF; c++) {
            sb.append((char) c);
        }
        TestInput input = TestInput.of(sb.toString(), "ok");
        byte[] bytes = input.stdinBytes();
        assertThat(bytes[0]).isEqualTo((byte) 0x80);
        assertThat(TestInput.fromStdinBytes(bytes)).isEqualTo(input);
    }

    @Test
    void noInputGivesNoBytes() {
        assertThat(TestInput.of().stdinBytes()).isEmpty();
        assertThat(TestInput.fromStdinBytes(new byte[0]).lines()).isEmpty();
    }

    @Test
    void rejectsLfAndWideCharacters() {
        assertThatThrownBy(() -> new TestInput(List.of("a\nb"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TestInput(List.of("\u0100"))).isInstanceOf(IllegalArgumentException.class);
    }
}
