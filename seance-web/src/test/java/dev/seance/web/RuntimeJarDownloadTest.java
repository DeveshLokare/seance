package dev.seance.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.seance.core.CobcAvailability;
import dev.seance.core.RepoPaths;
import dev.seance.core.Seance;
import dev.seance.core.samples.SampleFiles;
import dev.seance.core.translate.CompilationResult;
import dev.seance.core.translate.JavaCompilation;
import dev.seance.core.verify.RunRecord;
import dev.seance.core.verify.VerificationReport;
import dev.seance.core.verify.VerifyOptions;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The "Download .java" path end to end: download the runtime jar from the app, compile a sample's translation
 * against it with {@link JavaCompilation}, run it on a fixed input, and get the output that
 * {@link Seance#verify}'s Java side produced for the same input.
 */
@Tag("cobc")
class RuntimeJarDownloadTest {

    static final String SAMPLE = "payroll";
    static final long SEED = 20261204L;
    static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path temp;

    @Test
    void downloadedJarRunsTheDownloadedJavaLikeVerify() throws Exception {
        CobcAvailability.assumeCobc();
        Path servedJar = runtimeJar(temp.resolve("served"));
        Path downloaded = temp.resolve("download").resolve("seance-runtime.jar");
        Files.createDirectories(downloaded.getParent());
        String source = SampleFiles.read(RepoPaths.samples().resolve(SAMPLE + ".cbl"));

        String java;
        String className;
        try (TestApp app = TestApp.start(List.of(), "--seance.runtime-jar=" + servedJar)) {
            HttpResponse<Path> jar = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(app.uri("/download/seance-runtime.jar")).GET()
                            .timeout(Duration.ofSeconds(30)).build(),
                    HttpResponse.BodyHandlers.ofFile(downloaded));
            assertThat(jar.statusCode()).isEqualTo(200);
            assertThat(jar.headers().firstValue("Content-Disposition"))
                    .hasValue("attachment; filename=\"seance-runtime.jar\"");
            assertThat(Files.mismatch(downloaded, servedJar)).isEqualTo(-1L);

            HttpResponse<String> translated = app.post("/api/translate",
                    JSON.createObjectNode().put("source", source).toString());
            assertThat(translated.statusCode()).isEqualTo(200);
            JsonNode body = JSON.readTree(translated.body());
            java = body.get("java").textValue();
            className = body.get("className").textValue();
        }

        // What Verify saw for one fixed input: the first run of a fixed seed (MATCHED, so the Java output
        // equals the recorded output).
        VerificationReport report = Seance.verify(source, VerifyOptions.defaults().withRuns(1).withSeed(SEED),
                TestApp.runtimeEntry());
        assertThat(report.runRecords()).hasSize(1);
        RunRecord run = report.runRecords().get(0);
        assertThat(run.outcome()).isEqualTo(RunRecord.Outcome.MATCHED);
        assertThat(run.inputLines()).isNotEmpty();
        RunRecord.Details details = run.details().orElseThrow();
        assertThat(details.truncated()).isFalse();

        // The user's side: the downloaded file as the browser writes it (UTF-8, LF), compiled against the jar.
        Path javaFile = temp.resolve(className + ".java");
        Files.writeString(javaFile, java.replace("\r\n", "\n"), StandardCharsets.UTF_8);
        String downloadedJava = Files.readString(javaFile, StandardCharsets.UTF_8);
        try (CompilationResult compiled = new JavaCompilation(downloaded).compile(className, downloadedJava)) {
            assertThat(compiled.success()).as(compiled.diagnostics().toString()).isTrue();
            String output = run(downloaded, compiled.outputDirectory(), className, run.inputLines());
            assertThat(output).isEqualTo(details.cobolOutput());
        }
    }

    /** The runtime as a jar: the test classpath entry itself, or a jar built from its classes directory. */
    static Path runtimeJar(Path dir) throws IOException {
        Path entry = TestApp.runtimeEntry();
        Files.createDirectories(dir);
        Path jar = dir.resolve("seance-runtime.jar");
        if (Files.isRegularFile(entry)) {
            return Files.copy(entry, jar);
        }
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar));
             Stream<Path> files = Files.walk(entry)) {
            for (Path file : files.filter(Files::isRegularFile).sorted().toList()) {
                out.putNextEntry(new JarEntry(entry.relativize(file).toString().replace(File.separatorChar, '/')));
                Files.copy(file, out);
                out.closeEntry();
            }
        }
        return jar;
    }

    /** {@code java -cp seance-runtime.jar<sep>. ClassName} with the input lines on stdin; LF-normalized stdout. */
    static String run(Path jar, Path classes, String className, List<String> input) throws Exception {
        Path javaBin = Path.of(System.getProperty("java.home"), "bin", "java");
        Process process = new ProcessBuilder(List.of(javaBin.toString(), "-Xmx64m", "-cp",
                jar + File.pathSeparator + classes, className))
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
        try (OutputStream stdin = process.getOutputStream()) {
            for (String line : input) {
                stdin.write((line + "\n").getBytes(StandardCharsets.UTF_8));
            }
        }
        byte[] stdout = process.getInputStream().readAllBytes();
        assertThat(process.waitFor(30, TimeUnit.SECONDS)).isTrue();
        assertThat(process.exitValue()).isZero();
        return new String(stdout, StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
