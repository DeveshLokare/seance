package dev.seance.web.guard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.seance.core.verify.CobcRunner;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * The Cobc_Stand_In: a POSIX shell script named {@code cobc} on a one-directory lookup path. It appends the
 * arguments of every invocation to the Cobc_Call_Log, answers {@code --version} like GnuCOBOL 3.2.0, and
 * fails every compile. Skips the calling test on Windows, where the lookup needs a real {@code cobc.exe}.
 */
public final class CobcStandIn implements AutoCloseable {

    private final Path dir;
    private final Path bin;
    private final Path log;

    private CobcStandIn(Path dir) throws IOException {
        this.dir = dir;
        this.bin = Files.createDirectories(dir.resolve("bin"));
        this.log = dir.resolve("calls.log").toAbsolutePath();
        assertThat(log.toString()).as("the log path is single-quoted in the script").doesNotContain("'");
        String script = "#!/bin/sh\n"
                + "printf '%s\\n' \"$*\" >> '" + log + "'\n"
                + "if [ \"$1\" = \"--version\" ]; then\n"
                + "  echo 'cobc (GnuCOBOL) 3.2.0'\n"
                + "  exit 0\n"
                + "fi\n"
                + "echo 'cobc stand-in: compilation is not performed' >&2\n"
                + "exit 1\n";
        Path cobc = bin.resolve("cobc");
        Files.writeString(cobc, script, StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(cobc, PosixFilePermissions.fromString("rwxr-xr-x"));
    }

    /** Creates the stand-in, or skips the test (JUnit assumption) on Windows. */
    public static CobcStandIn create() {
        assumeFalse(System.getProperty("os.name", "").toLowerCase().contains("win"),
                "the Cobc_Stand_In is a POSIX shell script; skipped on Windows");
        try {
            return new CobcStandIn(Files.createTempDirectory("cobc-stand-in-"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The lookup path holding only the stand-in. */
    public String lookupPath() {
        return bin.toAbsolutePath().toString();
    }

    public CobcRunner runner() {
        return new CobcRunner(lookupPath());
    }

    /** The number of invocations so far (0 when the log does not exist). */
    public int calls() {
        return lines().size();
    }

    public List<String> lines() {
        try {
            return Files.exists(log) ? Files.readAllLines(log, StandardCharsets.UTF_8) : List.of();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void close() {
        try (Stream<Path> files = Files.walk(dir)) {
            files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException e) {
            // Best effort: the directory is in the temp area.
        }
    }
}
