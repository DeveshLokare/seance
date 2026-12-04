package dev.seance.core.translate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import dev.seance.core.Seance;
import dev.seance.core.TranslationResult;

class JavaCompilationTest {

    private static final String HELLO = """
            import dev.seance.runtime.*;

            public final class Hello {
                public static void main(String[] args) {
                    CobolIO.display("hi");
                }
            }
            """;

    private final JavaCompilation compilation = new JavaCompilation(RunHarness.runtimeEntry());

    @Test
    void compilesAgainstTheRuntimeAndWritesClassFiles() {
        try (CompilationResult result = compilation.compile("Hello", HELLO)) {
            assertThat(result.success()).isTrue();
            assertThat(result.diagnostics()).isEmpty();
            assertThat(result.outputDirectory().resolve("Hello.class")).exists();
        }
    }

    @Test
    void aTypeErrorGivesADiagnosticWithKindLineColumnAndMessage() {
        String broken = """
                public final class Broken {
                    int x = "text";
                }
                """;
        try (CompilationResult result = compilation.compile("Broken", broken)) {
            assertThat(result.success()).isFalse();
            assertThat(result.diagnostics()).hasSize(1);
            CompilerDiagnostic d = result.diagnostics().get(0);
            assertThat(d.kind()).isEqualTo("ERROR");
            assertThat(d.line()).isEqualTo(2);
            assertThat(d.column()).isEqualTo(13);
            assertThat(d.message()).contains("incompatible types");
        }
    }

    @Test
    void theRuntimeMustBeOnTheClasspath() {
        JavaCompilation withoutRuntime = new JavaCompilation(Path.of("no-such-directory"));
        try (CompilationResult result = withoutRuntime.compile("Hello", HELLO)) {
            assertThat(result.success()).isFalse();
            assertThat(result.diagnostics()).anyMatch(d -> d.message().contains("dev.seance.runtime"));
        }
    }

    @Test
    void nothingExceptTheRuntimeIsOnTheClasspath() {
        String usesTestLibrary = """
                public final class Uses {
                    Object o = org.assertj.core.api.Assertions.class;
                }
                """;
        try (CompilationResult result = compilation.compile("Uses", usesTestLibrary)) {
            assertThat(result.success()).isFalse();
        }
    }

    @Test
    void closeDeletesTheDirectoryAndMayBeCalledTwice() {
        CompilationResult result = compilation.compile("Hello", HELLO);
        Path dir = result.outputDirectory();
        assertThat(dir).exists();
        result.close();
        assertThat(dir).doesNotExist();
        result.close();
    }

    @Test
    void aFailedCompileStillHasADirectoryThatCloseDeletes() {
        CompilationResult result = compilation.compile("Bad", "public class Bad {");
        assertThat(result.success()).isFalse();
        assertThat(result.outputDirectory()).exists();
        result.close();
        assertThat(result.outputDirectory()).doesNotExist();
    }

    @Test
    void eachCompileGetsItsOwnFreshDirectory() {
        try (CompilationResult a = compilation.compile("Hello", HELLO);
                CompilationResult b = compilation.compile("Hello", HELLO)) {
            assertThat(a.outputDirectory()).isNotEqualTo(b.outputDirectory());
        }
    }

    @Test
    void aCompileWithinItsTimeoutReturnsTheResult() {
        Optional<CompilationResult> result = compilation.compile("Hello", HELLO, Duration.ofSeconds(30));
        assertThat(result).hasValueSatisfying(r -> assertThat(r.success()).isTrue());
        result.orElseThrow().close();
    }

    /** Regression for the compile timeout: a compile that outlives it is abandoned and still cleans up. */
    @Test
    void aCompileThatOutlivesItsTimeoutIsAbandonedAndDeletesItsDirectory() throws Exception {
        Set<Path> before = javacDirectories();
        StringBuilder big = new StringBuilder("public final class Big {\n");
        for (int k = 0; k < 3000; k++) {
            big.append("    int m").append(k).append("(int a) { return a * ").append(k).append(" + m")
                    .append(Math.max(0, k - 1)).append("(a - 1); }\n");
        }
        big.append("}\n");
        assertThat(compilation.compile("Big", big.toString(), Duration.ofMillis(1))).isEmpty();
        // The abandoned compiler thread deletes its output directory when it ends.
        long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        Set<Path> left = new HashSet<>(javacDirectories());
        left.removeAll(before);
        while (!left.isEmpty() && System.nanoTime() < deadline) {
            Thread.sleep(100);
            left = new HashSet<>(javacDirectories());
            left.removeAll(before);
        }
        assertThat(left).isEmpty();
    }

    @Test
    void aTimeoutMustBePositive() {
        assertThatThrownBy(() -> compilation.compile("Hello", HELLO, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static Set<Path> javacDirectories() throws IOException {
        try (Stream<Path> list = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
            return list.filter(p -> p.getFileName().toString().startsWith("seance-javac-"))
                    .collect(Collectors.toSet());
        }
    }

    @Test
    void aDeeplyNestedExpressionCompiles() throws Exception {
        // 99 nested parentheses, the deepest the front end accepts: a - (a - (a - ...)).
        StringBuilder expr = new StringBuilder("NUM");
        for (int k = 0; k < 99; k++) {
            expr.insert(0, "NUM - ( ").append(" )");
        }
        assertCompiles(wrap("COMPUTE DEC = " + expr));
    }

    @Test
    void aLongLeftLeaningChainCompiles() throws Exception {
        List<String> lines = new ArrayList<>();
        lines.add("COMPUTE DEC = NUM");
        for (int k = 0; k < 240; k++) {
            lines.add("    + NUM");
        }
        lines.set(lines.size() - 1, lines.get(lines.size() - 1) + ".");
        assertCompiles(lines);
    }

    private static List<String> wrap(String text) {
        // Cut at spaces into lines of at most 55 characters: columns past 72 would be dropped.
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (line.length() + word.length() + 1 > 55) {
                out.add(line.toString());
                line.setLength(0);
            }
            line.append(line.isEmpty() ? "" : " ").append(word);
        }
        out.add(line.toString());
        return out;
    }

    private static void assertCompiles(List<String> statements) throws Exception {
        // Statement lines become one sentence: the first line is the verb, the rest continue it.
        String[] procedure = new String[statements.size() + 1];
        procedure[0] = "P1.";
        for (int k = 0; k < statements.size(); k++) {
            procedure[k + 1] = "  " + statements.get(k);
        }
        procedure[procedure.length - 1] = procedure[procedure.length - 1] + (procedure[procedure.length - 1].endsWith(".") ? "" : ".");
        TranslationResult translated = Seance.translate(TranslatorTestSupport.source(procedure));
        try (CompilationResult result = new JavaCompilation(RunHarness.runtimeEntry())
                .compile(translated.className(), translated.javaSource())) {
            assertThat(result.diagnostics()).isEmpty();
            assertThat(result.success()).isTrue();
            assertThat(Files.exists(result.outputDirectory().resolve(translated.className() + ".class"))).isTrue();
        }
    }
}
