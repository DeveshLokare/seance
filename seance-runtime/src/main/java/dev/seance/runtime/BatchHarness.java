package dev.seance.runtime;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * Main class of a Batch_Child: runs a Generated_Program once per Input_Frame, each time in a fresh class loader.
 * Frames go to the real stdout only; everything else goes to stderr. Exit status: 0 at end of input, 1 after a
 * {@link VirtualMachineError}, 2 for bad arguments or unreadable classes, 3 for a protocol error.
 *
 * <p>Arguments: the directory with the compiled Generated_Program and its class name.
 */
public final class BatchHarness {

    private static final String RUNTIME_PACKAGE_PATH = "dev/seance/runtime/";
    /** Classes of the harness itself; the Generated_Program must not see them. */
    private static final String[] HARNESS_CLASSES =
            {"BatchHarness", "HarnessProtocol", "RunClassLoader", "CappedOutputStream"};

    private BatchHarness() {
    }

    public static void main(String[] args) {
        System.exit(run(args));
    }

    private static int run(String[] args) {
        if (args.length != 2) {
            System.err.println("usage: BatchHarness <class directory> <class name>");
            return 2;
        }
        OutputStream frames = new BufferedOutputStream(new FileOutputStream(FileDescriptor.out), 1 << 16);
        InputStream requests = new BufferedInputStream(new FileInputStream(FileDescriptor.in), 1 << 16);
        // Stray prints (from anything in this JVM) must not corrupt the frame stream.
        System.setOut(System.err);
        System.setIn(new ByteArrayInputStream(new byte[0]));

        Map<String, byte[]> classBytes;
        try {
            classBytes = loadClassBytes(Path.of(args[0]));
        } catch (IOException | URISyntaxException | RuntimeException e) {
            System.err.println("cannot read classes: " + e);
            return 2;
        }
        String className = args[1];
        if (!classBytes.containsKey(className)) {
            System.err.println("class not found in " + args[0] + ": " + className);
            return 2;
        }
        try {
            HarnessProtocol.writeReady(frames);
            while (true) {
                byte[] stdin = HarnessProtocol.readInput(requests);
                if (stdin == null) {
                    return 0;
                }
                boolean exitAfter = runOnce(classBytes, className, stdin, frames);
                if (exitAfter) {
                    return 1;
                }
            }
        } catch (HarnessProtocol.ProtocolException e) {
            System.err.println("protocol error: " + e.getMessage());
            return 3;
        } catch (IOException e) {
            // The parent closed the pipe; nothing more can be reported.
            return 0;
        }
    }

    /** Runs one Test_Input and sends its Result frame. Returns true when the harness must exit afterwards. */
    private static boolean runOnce(Map<String, byte[]> classBytes, String className, byte[] stdin,
                                   OutputStream frames) throws IOException {
        CappedOutputStream sink = new CappedOutputStream(HarnessProtocol.OUTPUT_CAP);
        Throwable thrown = null;
        try {
            ClassLoader loader = new RunClassLoader(classBytes, ClassLoader.getPlatformClassLoader());
            Class<?> io = Class.forName("dev.seance.runtime.CobolIO", true, loader);
            Method bind = io.getMethod("bind", InputStream.class, OutputStream.class);
            bind.invoke(null, new ByteArrayInputStream(stdin), sink);
            Method main = Class.forName(className, true, loader).getMethod("main", String[].class);
            main.invoke(null, (Object) new String[0]);
        } catch (InvocationTargetException e) {
            thrown = e.getCause() == null ? e : e.getCause();
        } catch (Throwable t) {
            thrown = t;
        }
        int kind;
        if (sink.limitReached()) {
            kind = HarnessProtocol.KIND_OUTPUT_LIMIT;
        } else {
            kind = thrown == null ? HarnessProtocol.KIND_COMPLETED : HarnessProtocol.KIND_CRASHED;
        }
        boolean exitAfter = thrown instanceof VirtualMachineError;
        String diagnostic = thrown == null ? "" : thrown.getClass().getName();
        int flags = exitAfter ? HarnessProtocol.FLAG_EXIT_AFTER : 0;
        thrown = null;
        HarnessProtocol.writeResult(frames, kind, flags, sink.bytes(), sink.size(), diagnostic);
        return exitAfter;
    }

    private static Map<String, byte[]> loadClassBytes(Path programDirectory) throws IOException, URISyntaxException {
        Map<String, byte[]> bytes = new HashMap<>();
        try (Stream<Path> walk = Files.walk(programDirectory)) {
            for (Path file : walk.filter(p -> p.toString().endsWith(".class")).toList()) {
                String relative = programDirectory.relativize(file).toString().replace('\\', '/');
                String name = relative.substring(0, relative.length() - ".class".length()).replace('/', '.');
                bytes.put(name, Files.readAllBytes(file));
            }
        }
        Path source = Path.of(BatchHarness.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        if (Files.isDirectory(source)) {
            Path runtimeDir = source.resolve(RUNTIME_PACKAGE_PATH);
            try (Stream<Path> walk = Files.walk(runtimeDir)) {
                for (Path file : walk.filter(p -> p.toString().endsWith(".class")).toList()) {
                    String relative = source.relativize(file).toString().replace('\\', '/');
                    addRuntimeClass(bytes, relative, Files.readAllBytes(file));
                }
            }
        } else {
            try (JarFile jar = new JarFile(source.toFile())) {
                for (Enumeration<JarEntry> entries = jar.entries(); entries.hasMoreElements();) {
                    JarEntry entry = entries.nextElement();
                    if (entry.getName().startsWith(RUNTIME_PACKAGE_PATH) && entry.getName().endsWith(".class")) {
                        try (InputStream in = jar.getInputStream(entry)) {
                            addRuntimeClass(bytes, entry.getName(), in.readAllBytes());
                        }
                    }
                }
            }
        }
        return Map.copyOf(bytes);
    }

    private static void addRuntimeClass(Map<String, byte[]> bytes, String path, byte[] content) {
        String simple = path.substring(RUNTIME_PACKAGE_PATH.length(), path.length() - ".class".length());
        for (String harness : HARNESS_CLASSES) {
            if (simple.equals(harness) || simple.startsWith(harness + "$")) {
                return;
            }
        }
        bytes.put(path.substring(0, path.length() - ".class".length()).replace('/', '.'), content);
    }
}
