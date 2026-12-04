package dev.seance.runtime;

import java.util.Map;

/**
 * A fresh class loader for one Run. Classes are defined from cached bytes, so every Run gets its own copy of
 * the Generated_Program and of every runtime class, and no static state carries over between Runs.
 */
final class RunClassLoader extends ClassLoader {

    private final Map<String, byte[]> classBytes;

    RunClassLoader(Map<String, byte[]> classBytes, ClassLoader parent) {
        super(parent);
        this.classBytes = classBytes;
    }

    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        byte[] bytes = classBytes.get(name);
        if (bytes == null) {
            throw new ClassNotFoundException(name);
        }
        return defineClass(name, bytes, 0, bytes.length);
    }
}
