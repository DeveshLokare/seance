package dev.seance.web;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/** The Séance web application: JSON API under {@code /api/} and the static UI. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class SeanceApplication {

    public static void main(String[] args) throws IOException {
        // java.io.tmpdir is read once at JVM start-up; the image entrypoint sets it to the Work_Dir.
        // Here we only make sure the directory exists, so Files.createTempDirectory works.
        ensureDirectory(Path.of(System.getProperty("java.io.tmpdir")));
        SpringApplication.run(SeanceApplication.class, args);
    }

    /** Creates {@code dir} and its parents when missing; does nothing when it exists. */
    static void ensureDirectory(Path dir) throws IOException {
        Files.createDirectories(dir);
    }
}
