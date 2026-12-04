package dev.seance.runtime;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * DISPLAY and ACCEPT on stdout and stdin, byte for byte like a GnuCOBOL program on Linux.
 *
 * <p>Both streams use ISO-8859-1, so each byte is one character. One stdin reader is shared by every
 * ACCEPT of the program. Generated programs are single threaded, so there is no locking.
 */
public final class CobolIO {

    private static final Pattern NUMERIC_TEXT = Pattern.compile("[+-]?(\\d+\\.?\\d*|\\.\\d+)");

    private static InputStream in;
    private static OutputStream out;

    private CobolIO() {
    }

    /** Replaces the streams used by later calls. For tests and harnesses; generated code never calls it. */
    public static void bind(InputStream input, OutputStream output) {
        in = new BufferedInputStream(input);
        out = output;
    }

    public static void display(Object... operands) {
        write(text(operands) + "\n");
    }

    public static void displayNoAdvancing(Object... operands) {
        write(text(operands));
    }

    /** ACCEPT into a numeric field. */
    public static void acceptInto(CobolNumeric target) {
        Optional<String> line = readLine();
        if (line.isEmpty()) {
            target.store(BigDecimal.ZERO);
            return;
        }
        String text = line.get();
        int size = target.integerDigits() + target.decimalDigits();
        if (text.length() > size) {
            text = text.substring(0, size);
        }
        target.store(parseNumeric(text).orElse(BigDecimal.ZERO));
    }

    /** ACCEPT into an alphanumeric field. */
    public static void acceptInto(CobolAlphanumeric target) {
        Optional<String> line = readLine();
        if (line.isEmpty()) {
            target.fill(' ');
        } else {
            target.store(line.get());
        }
    }

    /**
     * Numeric text as GnuCOBOL reads it: spaces, commas and carriage returns are dropped, then an
     * optional sign and digits with at most one decimal point. Anything else is invalid.
     */
    static Optional<BigDecimal> parseNumeric(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (int k = 0; k < text.length(); k++) {
            char c = text.charAt(k);
            if (c != ' ' && c != ',' && c != '\r') {
                sb.append(c);
            }
        }
        String s = sb.toString();
        if (!NUMERIC_TEXT.matcher(s).matches()) {
            return Optional.empty();
        }
        return Optional.of(new BigDecimal(s.startsWith("+") ? s.substring(1) : s));
    }

    private static String text(Object[] operands) {
        StringBuilder sb = new StringBuilder();
        for (Object o : operands) {
            switch (o) {
                case CobolNumeric n -> sb.append(n.display());
                case CobolAlphanumeric a -> sb.append(a.display());
                case String s -> sb.append(s);
                case null -> throw new IllegalArgumentException("null DISPLAY operand");
                default -> throw new IllegalArgumentException("unsupported DISPLAY operand: " + o.getClass());
            }
        }
        return sb.toString();
    }

    private static void write(String text) {
        try {
            OutputStream o = output();
            o.write(text.getBytes(StandardCharsets.ISO_8859_1));
            o.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The next line without its {@code \n}; a {@code \r} before it stays (probe T9). Empty at end of file. */
    private static Optional<String> readLine() {
        try {
            InputStream i = input();
            ByteArrayOutputStream line = new ByteArrayOutputStream();
            int b = i.read();
            if (b < 0) {
                return Optional.empty();
            }
            while (b >= 0 && b != '\n') {
                line.write(b);
                b = i.read();
            }
            return Optional.of(line.toString(StandardCharsets.ISO_8859_1));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static InputStream input() {
        if (in == null) {
            in = new BufferedInputStream(System.in);
        }
        return in;
    }

    private static OutputStream output() {
        if (out == null) {
            out = System.out;
        }
        return out;
    }
}
