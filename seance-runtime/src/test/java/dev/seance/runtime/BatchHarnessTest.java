package dev.seance.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Starts the harness as a child JVM, as the verifier does, with small hand-written programs. */
class BatchHarnessTest {

    @TempDir
    Path tmp;

    private Process child;
    private OutputStream toChild;
    private InputStream fromChild;
    private final ByteArrayOutputStream stderr = new ByteArrayOutputStream();

    private static Path runtimeClasses() throws URISyntaxException {
        return Path.of(CobolIO.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    private Path compile(String className, String source) throws IOException, URISyntaxException {
        Path src = Files.createDirectories(tmp.resolve("src-" + className));
        Path out = Files.createDirectories(tmp.resolve("classes-" + className));
        Path file = src.resolve(className + ".java");
        Files.writeString(file, source);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        int status = compiler.run(null, null, null, "-classpath", runtimeClasses().toString(), "-d", out.toString(),
                file.toString());
        assertThat(status).as("compile " + className).isZero();
        return out;
    }

    private void start(Path classes, String className) throws IOException, URISyntaxException {
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        ProcessBuilder pb = new ProcessBuilder(java.toString(), "-Xmx64m", "-cp", runtimeClasses().toString(),
                BatchHarness.class.getName(), classes.toString(), className);
        // Not the TempDir: Windows keeps a process's working directory locked while it winds down.
        pb.directory(Path.of(System.getProperty("user.dir")).toFile());
        child = pb.start();
        toChild = child.getOutputStream();
        fromChild = child.getInputStream();
        Thread drain = new Thread(() -> {
            try {
                child.getErrorStream().transferTo(stderr);
            } catch (IOException ignored) {
                // process ended
            }
        });
        drain.setDaemon(true);
        drain.start();
    }

    private HarnessProtocol.Result run(String... lines) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            sb.append(line).append('\n');
        }
        HarnessProtocol.writeInput(toChild, sb.toString().getBytes(StandardCharsets.ISO_8859_1));
        return HarnessProtocol.readResult(fromChild);
    }

    private static String text(HarnessProtocol.Result r) {
        return new String(r.stdout(), StandardCharsets.ISO_8859_1);
    }

    @AfterEach
    void cleanUp() throws InterruptedException {
        if (child != null) {
            child.destroyForcibly();
            // Windows keeps the working directory locked until the process is really gone.
            child.waitFor(10, TimeUnit.SECONDS);
        }
    }

    private static final String COUNTER = """
            import dev.seance.runtime.*;
            public final class Counter {
                static int count;
                public static void main(String[] args) {
                    try {
                        count++;
                        CobolAlphanumeric name = new CobolAlphanumeric(5);
                        CobolIO.acceptInto(name);
                        CobolIO.display("COUNT=" + count + " NAME=", name);
                        System.out.println("stray output");
                        StopRun.raise();
                    } catch (StopRun stop) {
                        // like the generated main
                    }
                }
            }
            """;

    @Test
    void readyFirstThenEveryRunSeesFreshStatics() throws Exception {
        start(compile("Counter", COUNTER), "Counter");
        assertThat(HarnessProtocol.readReady(fromChild)).isTrue();
        HarnessProtocol.Result first = run("ABC");
        HarnessProtocol.Result second = run("XY");
        assertThat(first.kind()).isEqualTo(HarnessProtocol.KIND_COMPLETED);
        assertThat(text(first)).isEqualTo("COUNT=1 NAME=ABC  \n");
        assertThat(second.kind()).isEqualTo(HarnessProtocol.KIND_COMPLETED);
        assertThat(text(second)).isEqualTo("COUNT=1 NAME=XY   \n");
    }

    @Test
    void strayPrintsDoNotReachTheFrameStream() throws Exception {
        start(compile("Counter", COUNTER), "Counter");
        HarnessProtocol.readReady(fromChild);
        HarnessProtocol.Result r = run("A");
        assertThat(text(r)).doesNotContain("stray");
        toChild.close();
        assertThat(child.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(stderr.toString()).contains("stray output");
    }

    @Test
    void aThrownExceptionIsCrashedWithItsClassNameAndPartialOutput() throws Exception {
        String source = """
                import dev.seance.runtime.*;
                public final class Boom {
                    public static void main(String[] args) {
                        CobolIO.display("partial");
                        throw new IllegalStateException("boom");
                    }
                }
                """;
        start(compile("Boom", source), "Boom");
        HarnessProtocol.readReady(fromChild);
        HarnessProtocol.Result r = run();
        assertThat(r.kind()).isEqualTo(HarnessProtocol.KIND_CRASHED);
        assertThat(r.diagnostic()).isEqualTo("java.lang.IllegalStateException");
        assertThat(text(r)).isEqualTo("partial\n");
        assertThat(r.exitAfter()).isFalse();
        // The child lives on and runs the next input.
        assertThat(run().kind()).isEqualTo(HarnessProtocol.KIND_CRASHED);
    }

    @Test
    void outputAtTheCapIsCompletedAndBeyondItIsOutputLimit() throws Exception {
        String source = """
                import dev.seance.runtime.*;
                public final class Flood {
                    public static void main(String[] args) {
                        String block = "x".repeat(1024);
                        for (int i = 0; i < 64; i++) {
                            CobolIO.display(block.substring(0, 1023));
                        }
                    }
                }
                """;
        start(compile("Flood", source), "Flood");
        HarnessProtocol.readReady(fromChild);
        HarnessProtocol.Result exact = run();
        assertThat(exact.kind()).isEqualTo(HarnessProtocol.KIND_COMPLETED);
        assertThat(exact.stdout()).hasSize(64 * 1024);
    }

    @Test
    void outputBeyondTheCapStopsTheRun() throws Exception {
        String source = """
                import dev.seance.runtime.*;
                public final class Endless {
                    public static void main(String[] args) {
                        while (true) {
                            CobolIO.display("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA");
                        }
                    }
                }
                """;
        start(compile("Endless", source), "Endless");
        HarnessProtocol.readReady(fromChild);
        HarnessProtocol.Result r = run();
        assertThat(r.kind()).isEqualTo(HarnessProtocol.KIND_OUTPUT_LIMIT);
        assertThat(r.stdout()).hasSize(64 * 1024);
    }

    @Test
    void aVirtualMachineErrorSendsTheFrameAndExitsWithOne() throws Exception {
        String source = """
                public final class Oom {
                    public static void main(String[] args) {
                        throw new OutOfMemoryError("test");
                    }
                }
                """;
        start(compile("Oom", source), "Oom");
        HarnessProtocol.readReady(fromChild);
        HarnessProtocol.Result r = run();
        assertThat(r.kind()).isEqualTo(HarnessProtocol.KIND_CRASHED);
        assertThat(r.exitAfter()).isTrue();
        assertThat(r.diagnostic()).isEqualTo("java.lang.OutOfMemoryError");
        assertThat(child.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(child.exitValue()).isEqualTo(1);
    }

    @Test
    void endOfInputExitsWithZero() throws Exception {
        start(compile("Counter", COUNTER), "Counter");
        HarnessProtocol.readReady(fromChild);
        toChild.close();
        assertThat(child.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(child.exitValue()).isZero();
    }

    @Test
    void badArgumentsExitWithTwo() throws Exception {
        start(tmp, "Missing");
        assertThat(child.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(child.exitValue()).isEqualTo(2);
    }

    @Test
    void aMalformedInputFrameExitsWithThree() throws Exception {
        start(compile("Counter", COUNTER), "Counter");
        HarnessProtocol.readReady(fromChild);
        toChild.write(new byte[] {'X', 0, 0, 0, 0});
        toChild.flush();
        assertThat(child.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(child.exitValue()).isEqualTo(3);
    }

    @Test
    void programsCannotSeeTheHarnessClasses() throws Exception {
        String source = """
                import dev.seance.runtime.*;
                public final class Peek {
                    public static void main(String[] args) {
                        try {
                            Class.forName("dev.seance.runtime.BatchHarness");
                            CobolIO.display("VISIBLE");
                        } catch (ClassNotFoundException e) {
                            CobolIO.display("HIDDEN");
                        }
                    }
                }
                """;
        start(compile("Peek", source), "Peek");
        HarnessProtocol.readReady(fromChild);
        assertThat(text(run())).isEqualTo("HIDDEN\n");
    }
}
