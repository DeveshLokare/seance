package dev.seance.web;

import dev.seance.runtime.CobolNumeric;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * The real application on a random port, for tests that need real HTTP (the jqwik properties, which cannot
 * use {@code @SpringBootTest}). Settings are command-line arguments, which override {@code application.yml}.
 */
public final class TestApp implements AutoCloseable {

    private final ConfigurableApplicationContext context;
    private final HttpClient http;
    private final int port;

    private TestApp(ConfigurableApplicationContext context) {
        this.context = context;
        this.port = ((WebServerApplicationContext) context).getWebServer().getPort();
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    /** Starts the app with the given {@code @TestConfiguration} classes and extra {@code --name=value} arguments. */
    public static TestApp start(List<Class<?>> testConfigs, String... extraArgs) {
        List<String> args = new ArrayList<>(List.of(
                "--server.port=0",
                "--seance.rate-limit-per-minute=10000",
                "--seance.llm.api-key=",
                "--seance.runtime-jar=" + runtimeEntry()));
        for (String extra : extraArgs) {
            // An extra argument replaces a default of the same name (Spring would join the two with a comma).
            String name = extra.contains("=") ? extra.substring(0, extra.indexOf('=') + 1) : extra;
            args.removeIf(a -> a.startsWith(name));
            args.add(extra);
        }
        List<Class<?>> sources = new ArrayList<>(testConfigs);
        ConfigurableApplicationContext ctx = new SpringApplicationBuilder(SeanceApplication.class)
                .sources(sources.toArray(Class<?>[]::new))
                .run(args.toArray(String[]::new));
        return new TestApp(ctx);
    }

    public static TestApp start() {
        return start(List.of());
    }

    /** The seance-runtime classes directory or jar, located the test way (structure.md). */
    public static Path runtimeEntry() {
        try {
            return Path.of(CobolNumeric.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    public int port() {
        return port;
    }

    public ConfigurableApplicationContext context() {
        return context;
    }

    public URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    public HttpResponse<String> post(String path, String json) {
        return send(HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .timeout(Duration.ofSeconds(120))
                .build());
    }

    public HttpResponse<String> get(String path) {
        return send(HttpRequest.newBuilder(uri(path)).GET().timeout(Duration.ofSeconds(30)).build());
    }

    public HttpResponse<String> send(HttpRequest request) {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        context.close();
    }
}
