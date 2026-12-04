package dev.seance.core.probe;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/** Test helper: compiles one COBOL source with the local {@code cobc} and runs it. */
public final class CobcRun {

    private static final long TIMEOUT_SECONDS = 10;

    private CobcRun() {
    }

    /** The result of compiling and running: {@code compiled} is false when cobc rejected the source. */
    public record Outcome(boolean compiled, String stdout) {
    }

    public static Outcome run(String cobolSource, byte[] stdin) throws IOException, InterruptedException {
        Path dir = Files.createTempDirectory("seance-cobc-run-");
        try {
            Path source = dir.resolve("prog.cbl");
            Files.writeString(source, cobolSource, StandardCharsets.ISO_8859_1);
            Process compile = new ProcessBuilder(List.of("cobc", "-x", "-o", "prog", "prog.cbl"))
                    .directory(dir.toFile()).redirectErrorStream(true).start();
            compile.getInputStream().readNBytes(64 * 1024);
            if (!compile.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                compile.destroyForcibly();
                throw new IllegalStateException("cobc did not finish");
            }
            if (compile.exitValue() != 0) {
                return new Outcome(false, "");
            }
            Process run = new ProcessBuilder(List.of(dir.resolve(isWindows() ? "prog.exe" : "prog").toString()))
                    .directory(dir.toFile()).start();
            try (OutputStream in = run.getOutputStream()) {
                in.write(stdin);
            } catch (IOException ignored) {
                // The program may exit before reading all of its input.
            }
            byte[] out = run.getInputStream().readNBytes(64 * 1024);
            if (!run.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                run.destroyForcibly();
                throw new IllegalStateException("the COBOL program did not finish");
            }
            String text = new String(out, StandardCharsets.ISO_8859_1);
            // The Windows build writes DISPLAY in text mode (CRLF); the recordings come from Linux.
            return new Outcome(true, isWindows() ? text.replace("\r\n", "\n") : text);
        } finally {
            deleteQuietly(dir);
        }
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    private static void deleteQuietly(Path dir) throws IOException {
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException e) {
                    p.toFile().deleteOnExit();
                }
            }
        }
    }
}
