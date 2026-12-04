package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.RepoPaths;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Source scan of the verify package: the safety rules of tech.md that a compiler cannot check. */
class VerifyArchitectureTest {

    private static final Path VERIFY_MAIN =
            RepoPaths.root().resolve("seance-core/src/main/java/dev/seance/core/verify");

    private static List<Path> sources() throws IOException {
        try (Stream<Path> files = Files.walk(VERIFY_MAIN)) {
            return files.filter(p -> p.toString().endsWith(".java")).toList();
        }
    }

    private static void assertNoneContain(String... fragments) throws IOException {
        for (Path file : sources()) {
            String text = Files.readString(file);
            for (String fragment : fragments) {
                assertThat(text).as("%s must not contain '%s'", file.getFileName(), fragment).doesNotContain(fragment);
            }
        }
    }

    @Test
    void noStandardStreamsInApplicationCode() throws IOException {
        assertNoneContain("System.out", "System.err");
    }

    @Test
    void generatedProgramsAreNeverLoadedInProcess() throws IOException {
        assertNoneContain("ClassLoader", "defineClass", "URLClassLoader", "Runtime.getRuntime().exec", ".exec(");
    }

    @Test
    void processBuilderIsUsedOnlyByProcessLauncher() throws IOException {
        for (Path file : sources()) {
            if (!file.getFileName().toString().equals("ProcessLauncher.java")) {
                assertThat(Files.readString(file)).as(file.getFileName().toString()).doesNotContain("ProcessBuilder");
            }
        }
        assertThat(Files.readString(VERIFY_MAIN.resolve("ProcessLauncher.java"))).contains("new ProcessBuilder(");
    }

    @Test
    void noShellInvocationLiterals() throws IOException {
        // ProcessLauncher holds the denylist of shell names, so it is the one file allowed to spell them.
        for (Path file : sources()) {
            if (file.getFileName().toString().equals("ProcessLauncher.java")) {
                continue;
            }
            String text = Files.readString(file);
            for (String fragment : List.of("\"cmd.exe\"", "\"/c\"", "\"sh -c\"", "\"-c\"", "\"bash\"", "\"sh\"")) {
                assertThat(text).as("%s must not contain %s", file.getFileName(), fragment).doesNotContain(fragment);
            }
        }
    }

    @Test
    void noTestLibrariesInMainCode() throws IOException {
        assertNoneContain("import net.jqwik", "import org.junit");
    }

    @Test
    void harnessClassesInTheRuntimeImportOnlyJavaPackages() throws IOException {
        Path dir = RepoPaths.root().resolve("seance-runtime/src/main/java/dev/seance/runtime");
        for (String name : List.of("BatchHarness", "HarnessProtocol", "RunClassLoader", "CappedOutputStream")) {
            for (String line : Files.readAllLines(dir.resolve(name + ".java"))) {
                if (line.startsWith("import ")) {
                    assertThat(line).as(name).startsWith("import java.");
                }
            }
        }
    }
}