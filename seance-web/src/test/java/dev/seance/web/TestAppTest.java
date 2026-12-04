package dev.seance.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.Test;

class TestAppTest {

    @Test
    void startsAnswersHealthAndStops() {
        TestApp app = TestApp.start();
        int port;
        try (app) {
            port = app.port();
            assertThat(port).isPositive();
            HttpResponse<String> health = app.get("/api/health");
            assertThat(health.statusCode()).isEqualTo(200);
            assertThat(health.body()).contains("\"status\":\"UP\"");
        }
        assertThat(app.context().isActive()).isFalse();
        assertThatThrownBy(() -> new TestAppProbe(port).get()).isInstanceOf(RuntimeException.class);
    }

    @Test
    void chunkedBodyOverTheLimitGives413OverRealHttp() {
        try (TestApp app = TestApp.start(List.of())) {
            byte[] big = ("{\"source\":\"" + "A".repeat(200_000) + "\"}").getBytes();
            HttpRequest request = HttpRequest.newBuilder(app.uri("/api/translate"))
                    .header("Content-Type", "application/json")
                    // ofInputStream has no known length, so the client sends the body chunked.
                    .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(big)))
                    .build();
            HttpResponse<String> response = app.send(request);
            assertThat(response.statusCode()).isEqualTo(413);
            assertThat(response.body())
                    .isEqualTo("{\"error\":\"Request body is larger than 128 KB\",\"line\":0,\"column\":0}");
        }
    }

    /** A plain client for a port after the app stopped. */
    private record TestAppProbe(int port) {
        HttpResponse<String> get() {
            try {
                return java.net.http.HttpClient.newHttpClient().send(
                        HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + port + "/api/health"))
                                .timeout(java.time.Duration.ofSeconds(5)).build(),
                        HttpResponse.BodyHandlers.ofString());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }
}
