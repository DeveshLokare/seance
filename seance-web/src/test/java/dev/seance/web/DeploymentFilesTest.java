package dev.seance.web;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.RepoPaths;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/** Static checks of the production image and deployment files. */
class DeploymentFilesTest {

    static String read(String relative) throws IOException {
        return Files.readString(RepoPaths.root().resolve(relative)).replace("\r\n", "\n");
    }

    /** The text of the last stage (from its FROM line to the end). */
    static String runtimeStage(String dockerfile) {
        int last = dockerfile.lastIndexOf("\nFROM ");
        return dockerfile.substring(last + 1);
    }

    @Test
    void dockerfileIsMultiStageWithAJdkRuntimeAndGnuCobol3() throws IOException {
        String dockerfile = read("Dockerfile");
        List<String> froms = dockerfile.lines().filter(l -> l.startsWith("FROM ")).toList();
        assertThat(froms).hasSizeGreaterThanOrEqualTo(2);
        assertThat(froms.get(0)).contains(" AS build");
        assertThat(froms.get(froms.size() - 1)).isEqualTo("FROM eclipse-temurin:21-jdk");
        String runtime = runtimeStage(dockerfile);
        assertThat(runtime).contains("gnucobol3").doesNotContain("gnucobol4");
        assertThat(dockerfile).doesNotContain("maven.test.skip").contains("-DskipTests");
    }

    @Test
    void dockerfileRunsAsNonRootWithHealthcheckAndJvmFlags() throws IOException {
        String runtime = runtimeStage(read("Dockerfile"));
        Matcher user = Pattern.compile("(?m)^USER\\s+(\\S+)").matcher(runtime);
        assertThat(user.find()).isTrue();
        assertThat(user.group(1)).isNotIn("root", "0");
        assertThat(runtime).containsPattern("(?m)^HEALTHCHECK .*\\n?.*curl[^\\n]*/api/health");
        assertThat(runtime).contains("curl");
        assertThat(runtime).contains("/opt/seance/seance-runtime.jar")
                .contains("SEANCE_RUNTIME_JAR=/opt/seance/seance-runtime.jar");
        String entrypoint = runtime.lines().filter(l -> l.startsWith("ENTRYPOINT")).findFirst().orElseThrow();
        assertThat(entrypoint).contains("-XX:MaxRAMPercentage=60", "-XX:-UsePerfData", "-Djava.io.tmpdir=",
                "exec java", "tini");
    }

    @Test
    void dockerignoreExcludesBuildOutputSecretsAndIdeFiles() throws IOException {
        List<String> lines = read(".dockerignore").lines().map(String::trim).toList();
        assertThat(lines).contains("**/target/", ".git/", "deploy/.env", "**/.jqwik-database", ".idea/",
                ".vscode/", "*.iml", ".kiro/");
    }

    static Path repo(String relative) {
        return RepoPaths.root().resolve(relative);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> compose() throws IOException {
        return (Map<String, Object>) new Yaml().load(read("deploy/docker-compose.yml"));
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> service(String name) throws IOException {
        return (Map<String, Object>) ((Map<String, Object>) compose().get("services")).get(name);
    }

    @Test
    @SuppressWarnings("unchecked")
    void seanceServiceIsSandboxedAndNotPublished() throws IOException {
        Map<String, Object> seance = service("seance");
        assertThat(seance).doesNotContainKey("ports");
        assertThat(seance.get("env_file")).isEqualTo(".env");
        assertThat(seance.get("restart")).isEqualTo("unless-stopped");
        assertThat(String.valueOf(seance.get("cpus"))).isEqualTo("2");
        assertThat(seance.get("mem_limit")).isEqualTo("3g");
        assertThat(seance.get("pids_limit")).isEqualTo(256);
        assertThat(seance.get("read_only")).isEqualTo(true);
        assertThat((List<Object>) seance.get("security_opt")).containsExactly("no-new-privileges:true");
        assertThat((List<Object>) seance.get("cap_drop")).containsExactly("ALL");
        assertThat((List<Object>) seance.get("tmpfs")).containsExactly("/tmp:exec,size=512m");
        assertThat(seance.get("healthcheck").toString()).contains("/api/health");
        @SuppressWarnings("unchecked")
        Map<String, Object> build = (Map<String, Object>) seance.get("build");
        assertThat(build.get("context")).isEqualTo("..");
        assertThat(build.get("dockerfile")).isEqualTo("Dockerfile");
    }

    @Test
    void caddyPublishesOnly80And443WithNamedVolumes() throws IOException {
        Map<String, Object> caddy = service("caddy");
        assertThat(caddy.get("image").toString()).startsWith("caddy:");
        assertThat(caddy.get("restart")).isEqualTo("unless-stopped");
        List<?> ports = (List<?>) caddy.get("ports");
        assertThat(ports).allSatisfy(p -> assertThat(p.toString()).matches("(80:80|443:443)(/udp)?"));
        assertThat(caddy.get("volumes").toString()).contains("caddy_data:/data", "caddy_config:/config");
        assertThat(caddy.get("environment").toString()).contains("SITE_ADDRESS").doesNotContain("SEANCE_");
        assertThat(caddy).doesNotContainKey("env_file");
        assertThat(compose().get("volumes").toString()).contains("caddy_data", "caddy_config");
    }

    @Test
    void bothServicesRotateTheirLogs() throws IOException {
        for (String name : List.of("seance", "caddy")) {
            String logging = service(name).get("logging").toString();
            assertThat(logging).as(name).contains("json-file", "max-size=10m", "max-file=3");
        }
    }

    @Test
    void caddyfileProxiesWithCompressionAndABodyLimit() throws IOException {
        String caddyfile = read("deploy/Caddyfile");
        assertThat(caddyfile).startsWith("{$SITE_ADDRESS} {");
        assertThat(caddyfile).contains("encode zstd gzip");
        assertThat(caddyfile).containsPattern("request_body /api/\\* \\{\\s*max_size 64KB\\s*}");
        assertThat(caddyfile).contains("reverse_proxy seance:8080");
    }

    static Map<String, String> envExample() throws IOException {
        Map<String, String> values = new LinkedHashMap<>();
        for (String line : read("deploy/.env.example").lines().toList()) {
            if (!line.isBlank() && !line.startsWith("#")) {
                int eq = line.indexOf('=');
                values.put(line.substring(0, eq), line.substring(eq + 1));
            }
        }
        return values;
    }

    @Test
    void envExampleListsEveryVariableWithACommentAndTheAppDefaults() throws IOException {
        Map<String, String> env = envExample();
        assertThat(env.keySet()).containsExactlyInAnyOrder("SITE_ADDRESS", "SEANCE_LLM_API_KEY", "SEANCE_LLM_MODEL",
                "SEANCE_LLM_FALLBACK_MODELS", "SEANCE_LLM_DAILY_CAP", "SEANCE_RATE_LIMIT_PER_MINUTE",
                "SEANCE_COMPILE_TIMEOUT", "SEANCE_WORK_DIR");
        List<String> lines = read("deploy/.env.example").lines().toList();
        for (int i = 0; i < lines.size(); i++) {
            if (!lines.get(i).isBlank() && !lines.get(i).startsWith("#")) {
                assertThat(lines.get(i - 1)).as("comment above " + lines.get(i)).startsWith("#");
                if (!lines.get(i).startsWith("SITE_ADDRESS")) {
                    assertThat(lines.get(i - 1)).containsIgnoringCase("default");
                }
            }
        }
        // Defaults in application.yml are ${VARIABLE:default}.
        Matcher placeholder = Pattern.compile("\\$\\{(SEANCE_[A-Z_]+):([^}]*)}")
                .matcher(read("seance-web/src/main/resources/application.yml"));
        int checked = 0;
        while (placeholder.find()) {
            if (env.containsKey(placeholder.group(1))) {
                assertThat(env.get(placeholder.group(1))).as(placeholder.group(1)).isEqualTo(placeholder.group(2));
                checked++;
            }
        }
        assertThat(checked).isEqualTo(6);
        assertThat(read("Dockerfile")).contains("SEANCE_WORK_DIR=" + env.get("SEANCE_WORK_DIR"));
    }

    @Test
    void gitignoreExcludesTheDeployEnvFile() throws IOException {
        assertThat(read(".gitignore").lines().map(String::trim)).contains("deploy/.env");
    }

    @Test
    void smokeTestShellScriptUsesOnlyCurlAndPosixTools() throws IOException {
        String script = read("scripts/smoke-test.sh");
        assertThat(script).startsWith("#!/bin/sh");
        for (String tool : List.of("jq", "python", "node", "wget", "perl", "awk", "bash")) {
            assertThat(script).as(tool).doesNotContainPattern("(^|[\\s|$(])" + tool + "\\b");
        }
        assertThat(script).contains("curl", "--max-time");
        String ps = read("scripts/smoke-test.ps1");
        assertThat(ps).contains("Invoke-WebRequest", "ConvertFrom-Json", "Measure-Command");
    }
}
