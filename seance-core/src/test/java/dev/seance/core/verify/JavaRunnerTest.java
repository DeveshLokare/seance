package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.seance.runtime.CobolNumeric;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

class JavaRunnerTest {

    private static final Duration T = Duration.ofSeconds(5);
    private static final Duration COMPILE = VerifyOptions.DEFAULT_COMPILE_TIMEOUT;
    /** The start-up of a child counts against the same limit, so it must leave room for a slow JVM start. */
    private static final Duration LOOP_TIMEOUT = Duration.ofSeconds(3);

    private static final String PROGRAM = """
            import dev.seance.runtime.*;
            public final class Prog {
                static int count;
                public static void main(String[] args) {
                    CobolAlphanumeric x = new CobolAlphanumeric(4);
                    CobolIO.acceptInto(x);
                    if (x.value().equals("LOOP")) {
                        while (true) { }
                    }
                    if (x.value().equals("NAP ")) {
                        try {
                            Thread.sleep(3000);
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                    CobolIO.display("OK " + (++count) + " " + x);
                }
            }
            """;

    /** Records every start and can rewrite the command line. */
    private static final class SpyLauncher extends ProcessLauncher {
        final List<List<String>> commands = new CopyOnWriteArrayList<>();
        final List<Set<String>> removals = new CopyOnWriteArrayList<>();
        UnaryOperator<List<String>> rewrite = UnaryOperator.identity();

        @Override
        Process start(VerificationContext ctx, List<String> command, Path dir, Map<String, String> env,
                      Set<String> removed) throws IOException {
            commands.add(List.copyOf(command));
            removals.add(Set.copyOf(removed));
            return super.start(ctx, rewrite.apply(command), dir, env, removed);
        }
    }

    private static Path runtimeEntry() throws URISyntaxException {
        return Path.of(CobolNumeric.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    private static JavaRunner runner(SpyLauncher launcher) throws URISyntaxException {
        return new JavaRunner(runtimeEntry(), launcher, Path.of(System.getProperty("java.home")));
    }

    private static RunSession ready(JavaRunner runner, VerificationContext ctx, String source) {
        Preparation prep = runner.prepare("Prog", source, ctx, COMPILE);
        assertThat(prep).isInstanceOf(Preparation.Ready.class);
        return ((Preparation.Ready) prep).session();
    }

    // ---- part 1: compile and launch ----

    /** Regression for the compile timeout: a javac run longer than it is TimedOut, and no child is started. */
    @Test
    void aCompileLongerThanTheCompileTimeoutIsTimedOut() throws Exception {
        SpyLauncher launcher = new SpyLauncher();
        StringBuilder big = new StringBuilder("public final class Prog {\n");
        for (int k = 0; k < 3000; k++) {
            big.append("    int m").append(k).append("(int a) { return a + ").append(k).append("; }\n");
        }
        big.append("}\n");
        try (VerificationContext ctx = VerificationContext.open(launcher)) {
            Preparation prep = runner(launcher).prepare("Prog", big.toString(), ctx, Duration.ofMillis(1));
            assertThat(prep).isInstanceOf(Preparation.TimedOut.class);
            assertThat(launcher.commands).isEmpty();
        }
    }

    @Test
    void severalRunsShareOneChildAndFreshStatics() throws Exception {
        SpyLauncher launcher = new SpyLauncher();
        try (VerificationContext ctx = VerificationContext.open(launcher);
                RunSession session = ready(runner(launcher), ctx, PROGRAM)) {
            for (String line : List.of("AB", "CD", "")) {
                RunOutcome outcome = session.run(TestInput.of(line), T);
                assertThat(outcome.kind()).isEqualTo(OutcomeKind.COMPLETED);
                assertThat(outcome.stdout()).isEqualTo("OK 1 " + (line + "    ").substring(0, 4) + "\n");
            }
            assertThat(launcher.commands).hasSize(1);
        }
    }

    @Test
    void aJavacErrorGivesRejectedWithLineAndColumn() throws Exception {
        SpyLauncher launcher = new SpyLauncher();
        try (VerificationContext ctx = VerificationContext.open(launcher)) {
            Preparation prep = runner(launcher).prepare("Prog", "public final class Prog { int x = \"s\"; }", ctx, COMPILE);
            assertThat(prep).isInstanceOf(Preparation.Rejected.class);
            Preparation.Rejected rejected = (Preparation.Rejected) prep;
            assertThat(rejected.message()).isEqualTo("The generated Java did not compile");
            assertThat(rejected.diagnostics()).matches("(?s)\\d+:\\d+ .*");
            assertThat(launcher.commands).isEmpty();
        }
    }

    @Test
    void theChildStartsWithTheMemoryLimitAndACleanEnvironment() throws Exception {
        SpyLauncher launcher = new SpyLauncher();
        try (VerificationContext ctx = VerificationContext.open(launcher);
                RunSession session = ready(runner(launcher), ctx, PROGRAM)) {
            session.run(TestInput.of("AB"), T);
            List<String> command = launcher.commands.get(0);
            assertThat(command.get(0)).contains("java");
            assertThat(command).contains("-Xmx64m", "-XX:+UseSerialGC", "-cp");
            assertThat(command.get(command.indexOf("-cp") + 1)).isEqualTo(runtimeEntry().toAbsolutePath().toString());
            assertThat(command).contains(JavaRunner.HARNESS_CLASS).endsWith("Prog");
            assertThat(launcher.removals.get(0))
                    .containsExactlyInAnyOrder("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS");
        }
    }

    @Test
    void aMissingHarnessClassIsUnavailable() throws Exception {
        SpyLauncher launcher = new SpyLauncher();
        launcher.rewrite = command -> {
            List<String> changed = new ArrayList<>(command);
            changed.set(changed.indexOf(JavaRunner.HARNESS_CLASS), "dev.seance.runtime.NoSuchHarness");
            return changed;
        };
        try (VerificationContext ctx = VerificationContext.open(launcher);
                RunSession session = ready(runner(launcher), ctx, PROGRAM)) {
            assertThatThrownBy(() -> session.run(TestInput.of("AB"), T))
                    .isInstanceOf(HarnessUnavailableException.class)
                    .hasMessageContaining("Java harness could not be started");
        }
    }

    // ---- part 2: timeouts, crashes, restarts ----

    @Test
    void aLoopingInputTimesOutAndTheNextInputRunsInANewChild() throws Exception {
        SpyLauncher launcher = new SpyLauncher();
        try (VerificationContext ctx = VerificationContext.open(launcher);
                RunSession session = ready(runner(launcher), ctx, PROGRAM)) {
            RunOutcome looped = session.run(TestInput.of("LOOP"), LOOP_TIMEOUT);
            assertThat(looped).isEqualTo(new RunOutcome(OutcomeKind.TIMEOUT, ""));
            RunOutcome next = session.run(TestInput.of("AB"), T);
            assertThat(next.kind()).isEqualTo(OutcomeKind.COMPLETED);
            assertThat(next.stdout()).isEqualTo("OK 1 AB  \n");
            assertThat(launcher.commands).hasSize(2);
        }
    }

    @Test
    void aChildKilledFromOutsideGivesCrashedAndARestart() throws Exception {
        SpyLauncher launcher = new SpyLauncher();
        try (VerificationContext ctx = VerificationContext.open(launcher);
                RunSession session = ready(runner(launcher), ctx, PROGRAM)) {
            assertThat(session.run(TestInput.of("AB"), T).kind()).isEqualTo(OutcomeKind.COMPLETED);
            long pid = ctx.startedPids().get(0);
            Thread killer = new Thread(() -> {
                try {
                    Thread.sleep(700);
                } catch (InterruptedException e) {
                    return;
                }
                ProcessHandle.of(pid).ifPresent(ProcessHandle::destroyForcibly);
            });
            killer.start();
            RunOutcome crashed = session.run(TestInput.of("NAP "), T);
            killer.join();
            assertThat(crashed).isEqualTo(new RunOutcome(OutcomeKind.CRASHED, ""));
            RunOutcome next = session.run(TestInput.of("CD"), T);
            assertThat(next.kind()).isEqualTo(OutcomeKind.COMPLETED);
            assertThat(launcher.commands).hasSize(2);
        }
    }

    @Test
    void aProgramThatLoopsOnEveryInputGivesTimeoutsNotUnavailable() throws Exception {
        SpyLauncher launcher = new SpyLauncher();
        try (VerificationContext ctx = VerificationContext.open(launcher);
                RunSession session = ready(runner(launcher), ctx, PROGRAM)) {
            for (int i = 0; i < 3; i++) {
                assertThat(session.run(TestInput.of("LOOP"), LOOP_TIMEOUT).kind())
                        .isEqualTo(OutcomeKind.TIMEOUT);
            }
            assertThat(launcher.commands).hasSize(3);
        }
    }

    @Test
    void closingTheSessionEndsTheChild() throws Exception {
        SpyLauncher launcher = new SpyLauncher();
        try (VerificationContext ctx = VerificationContext.open(launcher)) {
            RunSession session = ready(runner(launcher), ctx, PROGRAM);
            session.run(TestInput.of("AB"), T);
            long pid = ctx.startedPids().get(0);
            session.close();
            assertThat(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)).isFalse();
        }
    }

    @Test
    void aPauseBetweenRunsLongerThanTheTimeoutKeepsTheChild() throws Exception {
        SpyLauncher launcher = new SpyLauncher();
        try (VerificationContext ctx = VerificationContext.open(launcher);
                RunSession session = ready(runner(launcher), ctx, PROGRAM)) {
            Duration shortTimeout = Duration.ofSeconds(2);
            assertThat(session.run(TestInput.of("AB"), shortTimeout).kind()).isEqualTo(OutcomeKind.COMPLETED);
            Thread.sleep(3_000);
            RunOutcome again = session.run(TestInput.of("CD"), shortTimeout);
            assertThat(again.kind()).isEqualTo(OutcomeKind.COMPLETED);
            assertThat(again.stdout()).isEqualTo("OK 1 CD  \n");
            assertThat(launcher.commands).hasSize(1);
        }
    }}
