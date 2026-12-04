package dev.seance.web;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.RepoPaths;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReadmeTest {

    static String readme() throws IOException {
        return Files.readString(RepoPaths.root().resolve("README.md")).replace("\r\n", "\n");
    }

    @Test
    void hasTheRequiredSections() throws IOException {
        List<String> headings = readme().lines().filter(l -> l.startsWith("## ")).map(l -> l.substring(3)).toList();
        assertThat(headings).contains("Quick start", "Local development", "Architecture", "Supported COBOL subset",
                "Testing", "Configuration", "Security model", "Project notes", "License");
        String text = readme();
        assertThat(text).containsIgnoringCase("screenshot").containsIgnoringCase("live demo");
        assertThat(text).contains("```mermaid");
    }

    @Test
    void quickStartUsesDockerBuildAndRun() throws IOException {
        assertThat(readme()).contains("docker build -t seance .", "docker run -p 8080:8080 seance");
    }

    @Test
    void localDevelopmentStatesTheReactorNote() throws IOException {
        assertThat(readme()).contains("mvn -pl seance-web -am test").contains("mvn install");
    }

    @Test
    void listsEveryDeploymentVariableAndLinksTheNotes() throws IOException {
        String text = readme();
        for (String variable : DeploymentFilesTest.envExample().keySet()) {
            assertThat(text).as(variable).contains("`" + variable + "`");
        }
        assertThat(text).contains("(KIRO_NOTES.md)");
    }

    @Test
    void securityModelCoversTheRequiredTopics() throws IOException {
        String text = readme();
        String security = text.substring(text.indexOf("## Security model"), text.indexOf("## Project notes"));
        assertThat(security).contains("before `cobc`", "5 s per run", "64 KB", "-Xmx64m", "temporary directory",
                "2 verifications", "50 KB", "Rate limits", "read-only", "untrusted text");
    }
}
