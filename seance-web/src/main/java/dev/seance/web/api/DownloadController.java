package dev.seance.web.api;
import dev.seance.web.config.SeanceSettings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;
/**
 * {@code GET /download/seance-runtime.jar}: the runtime jar that downloaded Java needs, streamed from
 * {@code SEANCE_RUNTIME_JAR}. Outside {@code /api/*}, so it is not rate limited; cacheable for an hour and
 * revalidated with {@code Last-Modified}.
 */
@RestController
public class DownloadController {
    public static final String PATH = "/download/seance-runtime.jar";
    public static final String FILE_NAME = "seance-runtime.jar";
    public static final MediaType JAR = MediaType.parseMediaType("application/java-archive");
    public static final String MISSING = "The runtime jar is not available on this server";
    static final CacheControl CACHE = CacheControl.maxAge(Duration.ofHours(1)).cachePublic();
    private final SeanceSettings settings;
    public DownloadController(SeanceSettings settings) {
        this.settings = settings;
    }
    @GetMapping(PATH)
    public ResponseEntity<?> runtimeJar(WebRequest request) throws IOException {
        Path jar = settings.runtimeJar().isBlank() ? null : Path.of(settings.runtimeJar());
        if (jar == null || !Files.isRegularFile(jar)) {
            return ErrorResponses.entity(HttpStatus.NOT_FOUND, MISSING);
        }
        long lastModified = Files.getLastModifiedTime(jar).toMillis();
        if (request.checkNotModified(lastModified)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).cacheControl(CACHE).build();
        }
        Resource body = new FileSystemResource(jar);
        return ResponseEntity.ok()
                .contentType(JAR)
                .contentLength(Files.size(jar))
                .cacheControl(CACHE)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(FILE_NAME).build().toString())
                .body(body);
    }
}
