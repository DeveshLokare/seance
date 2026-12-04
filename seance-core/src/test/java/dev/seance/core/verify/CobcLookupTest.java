package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.io.TempDir;

class CobcLookupTest {

    @TempDir
    Path tmp;

    private Path dir(String name) throws IOException {
        return Files.createDirectories(tmp.resolve(name));
    }

    private static Path file(Path dir, String name) throws IOException {
        Path f = Files.writeString(dir.resolve(name), "x");
        f.toFile().setExecutable(true);
        return f;
    }

    private static String path(Path... dirs) {
        StringBuilder sb = new StringBuilder();
        for (Path d : dirs) {
            if (sb.length() > 0) {
                sb.append(File.pathSeparator);
            }
            sb.append(d);
        }
        return sb.toString();
    }

    @Test
    void windowsPrefersExeThenPlainThenBatchWithinOneDirectory() throws IOException {
        Path d = dir("a");
        file(d, "cobc.cmd");
        file(d, "cobc.bat");
        assertThat(CobcLookup.find(path(d), "Windows 11")).isInstanceOf(CobcLookup.BatchWrapper.class);
        Path plain = file(d, "cobc");
        assertThat(CobcLookup.find(path(d), "Windows 11")).isEqualTo(new CobcLookup.Found(plain.toAbsolutePath()));
        Path exe = file(d, "cobc.exe");
        assertThat(CobcLookup.find(path(d), "Windows 11")).isEqualTo(new CobcLookup.Found(exe.toAbsolutePath()));
    }

    @Test
    void windowsBatFileBeforeCmdFile() throws IOException {
        Path d = dir("a");
        file(d, "cobc.cmd");
        Path bat = file(d, "cobc.bat");
        assertThat(CobcLookup.find(path(d), "Windows 10")).isEqualTo(new CobcLookup.BatchWrapper(bat));
    }

    @Test
    void pathOrderBeatsNameOrder() throws IOException {
        Path first = dir("first");
        Path second = dir("second");
        file(first, "cobc.cmd");
        file(second, "cobc.exe");
        assertThat(CobcLookup.find(path(first, second), "Windows 11")).isInstanceOf(CobcLookup.BatchWrapper.class);
        assertThat(CobcLookup.find(path(second, first), "Windows 11")).isInstanceOf(CobcLookup.Found.class);
    }

    @Test
    void linuxIgnoresExeAndBatchNames() throws IOException {
        Path d = dir("a");
        file(d, "cobc.exe");
        file(d, "cobc.bat");
        file(d, "cobc.cmd");
        assertThat(CobcLookup.find(path(d), "Linux")).isInstanceOf(CobcLookup.NotFound.class);
        Path plain = file(d, "cobc");
        Assumptions.assumeTrue(Files.isExecutable(plain));
        assertThat(CobcLookup.find(path(d), "Linux")).isEqualTo(new CobcLookup.Found(plain.toAbsolutePath()));
    }

    @Test
    void linuxNeedsTheExecutableBit() throws IOException {
        Path d = dir("a");
        Path plain = Files.writeString(d.resolve("cobc"), "x");
        plain.toFile().setExecutable(false);
        Assumptions.assumeFalse(Files.isExecutable(plain), "file system has no executable bit");
        assertThat(CobcLookup.find(path(d), "Linux")).isInstanceOf(CobcLookup.NotFound.class);
    }

    @Test
    void blankAndMalformedEntriesAreSkipped() throws IOException {
        Path d = dir("a");
        Path exe = file(d, "cobc.exe");
        String lookup = " " + File.pathSeparator + File.pathSeparator + "bad\0dir" + File.pathSeparator + d;
        assertThat(CobcLookup.find(lookup, "Windows 11")).isEqualTo(new CobcLookup.Found(exe.toAbsolutePath()));
    }

    @Test
    void emptyOrNullPathFindsNothing() {
        assertThat(CobcLookup.find(null, "Linux")).isInstanceOf(CobcLookup.NotFound.class);
        assertThat(CobcLookup.find("  ", "Windows 11")).isInstanceOf(CobcLookup.NotFound.class);
    }
}