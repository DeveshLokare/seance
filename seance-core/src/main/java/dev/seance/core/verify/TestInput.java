package dev.seance.core.verify;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The stdin lines of one Run. Every line is ISO-8859-1 text without {@code \n}; on the wire each line is
 * followed by a single {@code \n}.
 */
public record TestInput(List<String> lines) {

    public TestInput {
        lines = List.copyOf(lines);
        for (String line : lines) {
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                if (c == '\n' || c > 0xFF) {
                    throw new IllegalArgumentException("A Test_Input line holds only ISO-8859-1 characters without \\n");
                }
            }
        }
    }

    public static TestInput of(String... lines) {
        return new TestInput(List.of(lines));
    }

    /** Every line followed by {@code \n}, in ISO-8859-1. */
    public byte[] stdinBytes() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (String line : lines) {
            out.writeBytes(line.getBytes(StandardCharsets.ISO_8859_1));
            out.write('\n');
        }
        return out.toByteArray();
    }

    /** The inverse of {@link #stdinBytes()}: splits on {@code \n}; a missing final {@code \n} still ends a line. */
    public static TestInput fromStdinBytes(byte[] bytes) {
        List<String> lines = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < bytes.length; i++) {
            if (bytes[i] == '\n') {
                lines.add(new String(bytes, start, i - start, StandardCharsets.ISO_8859_1));
                start = i + 1;
            }
        }
        if (start < bytes.length) {
            lines.add(new String(bytes, start, bytes.length - start, StandardCharsets.ISO_8859_1));
        }
        return new TestInput(lines);
    }
}