package dev.seance.core.translate;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;

import org.junit.jupiter.api.Assertions;

import dev.seance.core.Seance;
import dev.seance.core.TranslationResult;
import dev.seance.runtime.CobolNumeric;

/**
 * Test-only helper: translates COBOL, compiles the Java, and runs its {@code main} in an isolated class
 * loader with the given stdin lines. It runs trusted test programs inside the test JVM; production code
 * never does this (child processes only).
 */
public final class RunHarness {

    private RunHarness() {
    }

    /** The runtime classes directory or jar, found the way tech.md says. */
    public static Path runtimeEntry() {
        try {
            return Path.of(CobolNumeric.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (java.net.URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Translates and compiles, failing the test with the diagnostics when javac rejects the output. */
    public static CompilationResult compile(TranslationResult translated) {
        CompilationResult result = new JavaCompilation(runtimeEntry()).compile(translated.className(),
                translated.javaSource());
        if (!result.success()) {
            String diagnostics = String.join("\n", result.diagnostics().stream()
                    .map(d -> d.kind() + " " + d.line() + ":" + d.column() + " " + d.message()).toList());
            result.close();
            Assertions.fail("generated Java does not compile:\n" + diagnostics + "\n--- source ---\n"
                    + translated.javaSource());
        }
        return result;
    }

    /** Translates {@code cobol}, runs it on {@code stdin}, and returns stdout as ISO-8859-1 text. */
    public static String run(String cobol, String stdin) {
        return run(Seance.translate(cobol), stdin.getBytes(StandardCharsets.ISO_8859_1));
    }

    public static String run(String cobol) {
        return run(cobol, "");
    }

    public static String run(TranslationResult translated, byte[] stdin) {
        try (CompilationResult compiled = compile(translated)) {
            return execute(translated.className(), compiled.outputDirectory(), stdin);
        }
    }

    /** Runs compiled output under a 5 second limit; an uncaught exception from main fails the test. */
    public static String execute(String className, Path outputDirectory, byte[] stdin) {
        return Assertions.assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            URL[] urls = {outputDirectory.toUri().toURL(), runtimeEntry().toUri().toURL()};
            try (URLClassLoader loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                Class<?> io = loader.loadClass("dev.seance.runtime.CobolIO");
                io.getMethod("bind", InputStream.class, OutputStream.class).invoke(null,
                        new ByteArrayInputStream(stdin), out);
                Class<?> program = loader.loadClass(className);
                try {
                    program.getMethod("main", String[].class).invoke(null, (Object) new String[0]);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
                return out.toString(StandardCharsets.ISO_8859_1);
            }
        });
    }

    /** Asserts the runtime on the harness class path is the one the generated code is compiled against. */
    static void checkRuntimeEntry() {
        assertThat(runtimeEntry()).exists();
    }
}
