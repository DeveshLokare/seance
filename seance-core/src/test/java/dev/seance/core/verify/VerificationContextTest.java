package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class VerificationContextTest {

    @Test
    void closeDeletesNestedDirectories() throws IOException {
        Path root;
        List<Path> dirs;
        try (VerificationContext ctx = VerificationContext.open(new ProcessLauncher())) {
            Path a = ctx.newDirectory("a-");
            Files.createDirectories(a.resolve("deep/er"));
            Files.writeString(a.resolve("deep/er/file.txt"), "x");
            Files.writeString(ctx.newDirectory("b-").resolve("f"), "y");
            root = ctx.root();
            dirs = ctx.createdDirectories();
        }
        assertThat(root).doesNotExist();
        assertThat(dirs).hasSize(3).allSatisfy(d -> assertThat(d).doesNotExist());
    }

    @Test
    void aDeleteThatFailsTwiceIsRetried() throws IOException {
        Map<Path, Integer> failures = new HashMap<>();
        List<Path> attempts = new ArrayList<>();
        VerificationContext.Deleter flaky = path -> {
            attempts.add(path);
            if (path.getFileName().toString().equals("locked.exe") && failures.merge(path, 1, Integer::sum) <= 2) {
                throw new java.nio.file.AccessDeniedException(path.toString());
            }
            Files.delete(path);
        };
        Path root;
        try (VerificationContext ctx = VerificationContext.open(new ProcessLauncher(), flaky)) {
            Files.writeString(ctx.newDirectory("a-").resolve("locked.exe"), "x");
            root = ctx.root();
        }
        assertThat(root).doesNotExist();
        assertThat(attempts.stream().filter(p -> p.getFileName().toString().equals("locked.exe"))).hasSize(3);
    }

    @Test
    void aPermanentlyLockedFileEndsTheRetryWithinAboutTwoSeconds() throws IOException {
        VerificationContext.Deleter locked = path -> {
            if (path.getFileName().toString().equals("locked.exe")) {
                throw new java.nio.file.AccessDeniedException(path.toString());
            }
            Files.delete(path);
        };
        Path root;
        long start = System.nanoTime();
        try (VerificationContext ctx = VerificationContext.open(new ProcessLauncher(), locked)) {
            Files.writeString(ctx.newDirectory("a-").resolve("locked.exe"), "x");
            root = ctx.root();
        }
        long millis = (System.nanoTime() - start) / 1_000_000;
        assertThat(millis).isBetween(1_500L, 6_000L);
        // Clean up what the fake refused to delete.
        try (var walk = Files.walk(root)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    @Test
    void resourcesAreClosedEvenWhenTheBodyThrows() {
        List<String> closed = new ArrayList<>();
        Path[] root = new Path[1];
        assertThatThrownBy(() -> {
            try (VerificationContext ctx = VerificationContext.open(new ProcessLauncher())) {
                root[0] = ctx.root();
                ctx.register((AutoCloseable) () -> closed.add("one"));
                ctx.register((AutoCloseable) () -> {
                    closed.add("two");
                    throw new IllegalStateException("close failed");
                });
                throw new IllegalArgumentException("boom");
            }
        }).isInstanceOf(IllegalArgumentException.class);
        assertThat(closed).containsExactly("one", "two");
        assertThat(root[0]).doesNotExist();
    }

    @Test
    void closeIsIdempotent() {
        VerificationContext ctx = VerificationContext.open(new ProcessLauncher());
        ctx.close();
        ctx.close();
        assertThat(ctx.root()).doesNotExist();
    }
}