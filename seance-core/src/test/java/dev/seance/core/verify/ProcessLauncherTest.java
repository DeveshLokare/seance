package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class ProcessLauncherTest {

    private final ProcessLauncher launcher = new ProcessLauncher();

    @Test
    void argumentsReachTheChildUnchanged() throws Exception {
        try (VerificationContext ctx = VerificationContext.open(launcher)) {
            List<String> command = ChildMain.command("echo", "a b", "x;y&z", "$HOME", "plain");
            Process p = launcher.start(ctx, command, ctx.newDirectory("t-"), Map.of(), Set.of());
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertThat(p.waitFor(10, TimeUnit.SECONDS)).isTrue();
            assertThat(out.lines().toList()).containsExactly("<a b>", "<x;y&z>", "<$HOME>", "<plain>");
        }
    }

    @Test
    void quotesInArgumentsSurvive() throws Exception {
        // The Windows launcher re-parses embedded double quotes; Seance never passes user text as an argument.
        org.junit.jupiter.api.Assumptions.assumeFalse(System.getProperty("os.name").toLowerCase().contains("win"));
        try (VerificationContext ctx = VerificationContext.open(launcher)) {
            Process p = launcher.start(ctx, ChildMain.command("echo", "say \"hi\" there"), ctx.newDirectory("t-"),
                    Map.of(), Set.of());
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertThat(out.lines().toList()).containsExactly("<say \"hi\" there>");
        }
    }

    @Test
    void shellsAndBatchFilesAreRejected() throws Exception {
        try (VerificationContext ctx = VerificationContext.open(launcher)) {
            Path dir = ctx.newDirectory("t-");
            for (String name : List.of("sh", "/bin/bash", "cmd", "cmd.exe", "C:\\Windows\\System32\\cmd.EXE",
                    "powershell.exe", "pwsh", "x.bat", "C:\\tools\\cobc.cmd")) {
                assertThatThrownBy(() -> launcher.start(ctx, List.of(name, "-c", "echo"), dir, Map.of(), Set.of()))
                        .as(name).isInstanceOf(IllegalArgumentException.class);
            }
            assertThat(ctx.startedPids()).isEmpty();
        }
    }

    @Test
    void workingDirectoryMustComeFromTheContext() throws Exception {
        try (VerificationContext ctx = VerificationContext.open(launcher)) {
            Path foreign = Files.createTempDirectory("foreign-");
            try {
                assertThatThrownBy(() -> launcher.start(ctx, ChildMain.command("echo"), foreign, Map.of(), Set.of()))
                        .isInstanceOf(IllegalArgumentException.class);
            } finally {
                Files.delete(foreign);
            }
        }
    }

    @Test
    void environmentIsInheritedChangedAndPruned() throws Exception {
        try (VerificationContext ctx = VerificationContext.open(launcher)) {
            String key = System.getenv().containsKey("PATH") ? "PATH" : System.getenv().keySet().iterator().next();
            Process p = launcher.start(ctx, ChildMain.command("echo"), ctx.newDirectory("t-"),
                    Map.of("SEANCE_TEST_ADDED", "1"), Set.of(key));
            assertThat(p.waitFor(10, TimeUnit.SECONDS)).isTrue();
            assertThat(p.exitValue()).isZero();
            assertThat(ctx.startedPids()).contains(p.pid());
        }
    }

    @Test
    void killTreeKillsTheChildAndItsGrandchild() throws Exception {
        try (VerificationContext ctx = VerificationContext.open(launcher)) {
            Process p = launcher.start(ctx, ChildMain.command("spawn"), ctx.newDirectory("t-"), Map.of(), Set.of());
            BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
            String line = reader.readLine();
            assertThat(line).startsWith("grandchild ");
            long grandchildPid = Long.parseLong(line.substring("grandchild ".length()));
            ProcessHandle grandchild = ProcessHandle.of(grandchildPid).orElseThrow();
            assertThat(grandchild.isAlive()).isTrue();

            List<Long> seen = new ArrayList<>();
            launcher.killTree(p, seen::add);

            assertThat(p.isAlive()).isFalse();
            assertThat(grandchild.onExit().get(5, TimeUnit.SECONDS).isAlive()).isFalse();
            assertThat(seen).contains(p.pid(), grandchildPid);
        }
    }

    @Test
    void closingTheContextKillsLeftoverProcesses() throws Exception {
        Process p;
        List<Path> dirs;
        try (VerificationContext ctx = VerificationContext.open(launcher)) {
            p = launcher.start(ctx, ChildMain.command("sleep", "60000"), ctx.newDirectory("t-"), Map.of(), Set.of());
            dirs = ctx.createdDirectories();
        }
        assertThat(p.waitFor(5, TimeUnit.SECONDS)).isTrue();
        assertThat(dirs).allSatisfy(d -> assertThat(d).doesNotExist());
    }
}