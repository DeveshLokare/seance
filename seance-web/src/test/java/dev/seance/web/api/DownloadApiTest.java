package dev.seance.web.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import dev.seance.web.config.SeanceSettings;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** {@code GET /download/seance-runtime.jar}: the configured file as an attachment, or a 404 Error_Body. */
@SpringBootTest(properties = {"seance.llm.api-key=", "seance.rate-limit-per-minute=1"})
@AutoConfigureMockMvc
class DownloadApiTest {

    static final Path DIR;
    static final Path JAR;
    static final byte[] CONTENT = {'P', 'K', 3, 4, 0, 1, 2, (byte) 0xFF};

    static {
        try {
            DIR = Files.createTempDirectory("seance-download-test");
            JAR = DIR.resolve("seance-runtime.jar");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void runtimeJar(DynamicPropertyRegistry registry) {
        registry.add("seance.runtime-jar", JAR::toString);
    }

    @Autowired
    MockMvc mvc;

    static void assertErrorBody(MvcResult result, int status, String message) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(status);
        JsonNode body = ApiTestSupport.assertErrorBody(result);
        assertThat(body.get("error").textValue()).isEqualTo(message);
    }

    @AfterEach
    void removeJar() throws IOException {
        Files.deleteIfExists(JAR);
    }

    @Test
    void streamsTheJarAsACacheableAttachment() throws Exception {
        Files.write(JAR, CONTENT);
        MvcResult result = mvc.perform(get(DownloadController.PATH)).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentType()).isEqualTo("application/java-archive");
        assertThat(result.getResponse().getHeader(HttpHeaders.CONTENT_DISPOSITION))
                .isEqualTo("attachment; filename=\"seance-runtime.jar\"");
        assertThat(result.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("max-age=3600, public");
        assertThat(result.getResponse().getHeader(HttpHeaders.LAST_MODIFIED)).isNotBlank();
        assertThat(result.getResponse().getContentAsByteArray()).isEqualTo(CONTENT);
        assertThat(result.getResponse().getHeader("Content-Security-Policy")).isNotBlank();
        assertThat(result.getResponse().getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
    }

    @Test
    void answersARevalidationWithNotModified() throws Exception {
        Files.write(JAR, CONTENT);
        String lastModified = mvc.perform(get(DownloadController.PATH)).andReturn().getResponse()
                .getHeader(HttpHeaders.LAST_MODIFIED);
        MvcResult again = mvc.perform(get(DownloadController.PATH).header(HttpHeaders.IF_MODIFIED_SINCE, lastModified))
                .andReturn();
        assertThat(again.getResponse().getStatus()).isEqualTo(304);
        assertThat(again.getResponse().getContentAsByteArray()).isEmpty();
    }

    @Test
    void isNotRateLimited() throws Exception {
        Files.write(JAR, CONTENT);
        // The limit is 1 per minute in this context; the download is outside /api/* and is never counted.
        for (int i = 0; i < 5; i++) {
            assertThat(mvc.perform(get(DownloadController.PATH)).andReturn().getResponse().getStatus())
                    .isEqualTo(200);
        }
    }

    @Test
    void missingFileGivesA404ErrorBody() throws Exception {
        MvcResult result = mvc.perform(get(DownloadController.PATH)).andReturn();
        assertErrorBody(result, 404, DownloadController.MISSING);
        assertThat(result.getResponse().getHeader(HttpHeaders.CONTENT_DISPOSITION)).isNull();
    }

    @Test
    void aDirectoryIsNotAJar() throws Exception {
        Files.createDirectories(JAR);
        try {
            assertErrorBody(mvc.perform(get(DownloadController.PATH)).andReturn(), 404, DownloadController.MISSING);
        } finally {
            Files.delete(JAR);
        }
    }

    @Test
    void onlyGetIsAllowed() throws Exception {
        assertThat(mvc.perform(post(DownloadController.PATH)).andReturn().getResponse().getStatus()).isEqualTo(405);
    }

    @Test
    void unsetSettingGivesA404() throws Exception {
        MockMvc standalone = MockMvcBuilders.standaloneSetup(new DownloadController(new SeanceSettings("", "10")))
                .setControllerAdvice(new ApiExceptionHandler()).build();
        assertErrorBody(standalone.perform(get(DownloadController.PATH)).andReturn(), 404, DownloadController.MISSING);
    }
}
