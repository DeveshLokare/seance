package dev.seance.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The Docker test runner is a set of files; these checks catch the mistakes that only show up in a container. */
class DockerRunnerFilesTest {

    private static final Path ROOT = RepoPaths.root();
    private static final List<Path> SCRIPTS = List.of(
            ROOT.resolve("scripts/test-in-docker.sh"),
            ROOT.resolve("scripts/test-in-docker.ps1"),
            ROOT.resolve("scripts/docker/test-build.sh"));

    private static String read(Path p) throws IOException {
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    @Test
    void allFilesExist() {
        assertThat(ROOT.resolve("Dockerfile.test")).isRegularFile();
        SCRIPTS.forEach(p -> assertThat(p).isRegularFile());
    }

    @Test
    void theTestImageIsDerivedFromTheDevImage() throws IOException {
        String dockerfile = read(ROOT.resolve("Dockerfile.test"));
        assertThat(dockerfile.lines().filter(l -> l.startsWith("FROM ")).toList()).containsExactly("FROM seance-cobc-dev");
        assertThat(dockerfile).contains("COPY --from=maven:3.9.9-eclipse-temurin-21 /usr/share/maven /opt/maven");
        assertThat(dockerfile).doesNotContain("apt-get").doesNotContain("gnucobol");
    }

    @Test
    void noShellStringsAndNoEvalAreUsed() throws IOException {
        for (Path script : SCRIPTS) {
            String text = read(script);
            assertThat(text).as(script.getFileName().toString()).doesNotContain("sh -c").doesNotContain("eval ")
                    .doesNotContain("Invoke-Expression").doesNotContain("cmd /c");
        }
    }

    @Test
    void bothScriptsPassTheThoroughProfile() throws IOException {
        assertThat(read(ROOT.resolve("scripts/test-in-docker.sh"))).contains("--thorough").contains("-Pthorough");
        assertThat(read(ROOT.resolve("scripts/test-in-docker.ps1"))).contains("-Thorough").contains("-Pthorough");
    }

    @Test
    void bothScriptsValidateTheCpuCountAndExitWithTwo() throws IOException {
        assertThat(read(ROOT.resolve("scripts/test-in-docker.sh"))).contains("^[0-9]+(\\.[0-9]+)?$").contains("exit 2");
        assertThat(read(ROOT.resolve("scripts/test-in-docker.ps1"))).contains("^[0-9]+(\\.[0-9]+)?$").contains("exit 2")
                .contains("exit $LASTEXITCODE");
    }

    @Test
    void theContainerRunMountsTheSourceReadOnlyAndKeepsAMavenCache() throws IOException {
        for (String name : List.of("scripts/test-in-docker.sh", "scripts/test-in-docker.ps1")) {
            assertThat(read(ROOT.resolve(name))).contains(":/src:ro").contains("seance-m2:/home/probe/.m2")
                    .contains("seance-test-build");
        }
        assertThat(read(ROOT.resolve("scripts/docker/test-build.sh"))).contains("mvn -q clean verify");
    }

    @Test
    void shellScriptsHaveLfLineEndings() throws IOException {
        for (Path script : List.of(ROOT.resolve("scripts/test-in-docker.sh"), ROOT.resolve("scripts/docker/test-build.sh"))) {
            assertThat(Files.readAllBytes(script)).as(script.getFileName().toString())
                    .doesNotContain((byte) '\r');
        }
        assertThat(read(ROOT.resolve(".gitattributes"))).contains("scripts/*.sh text eol=lf")
                .contains("scripts/docker/*.sh text eol=lf");
    }
}
