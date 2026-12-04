package dev.seance.core.verify;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Test helper: a tiny program started as a child JVM. Modes: echo, sleep, spawn, flood. */
public final class ChildMain {

    private ChildMain() {
    }

    public static void main(String[] args) throws Exception {
        switch (args[0]) {
            case "echo" -> {
                for (int i = 1; i < args.length; i++) {
                    System.out.println("<" + args[i] + ">");
                }
            }
            case "sleep" -> Thread.sleep(Long.parseLong(args[1]));
            case "spawn" -> {
                // Starts a grandchild JVM that sleeps, prints its pid, then sleeps itself.
                Process grandchild = new ProcessBuilder(command("sleep", "60000")).inheritIO().start();
                System.out.println("grandchild " + grandchild.pid());
                System.out.flush();
                Thread.sleep(60_000);
            }
            case "flood" -> {
                byte[] block = new byte[1024];
                java.util.Arrays.fill(block, (byte) 'x');
                while (true) {
                    System.out.write(block, 0, block.length);
                    System.out.flush();
                }
            }
            default -> throw new IllegalArgumentException(args[0]);
        }
    }

    /** The command line that starts this class in a child JVM with the given arguments. */
    public static List<String> command(String... args) throws URISyntaxException {
        Path classes = Path.of(ChildMain.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.add("-Xmx32m");
        command.add("-cp");
        command.add(classes.toString());
        command.add(ChildMain.class.getName());
        command.addAll(List.of(args));
        return command;
    }
}