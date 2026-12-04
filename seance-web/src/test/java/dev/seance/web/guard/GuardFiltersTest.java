package dev.seance.web.guard;

import static dev.seance.web.api.ApiTestSupport.assertErrorBody;
import static dev.seance.web.api.ApiTestSupport.sample;
import static dev.seance.web.api.ApiTestSupport.sourceBody;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import dev.seance.core.explain.ExplanationResult;
import dev.seance.core.explain.ExplanationService;
import dev.seance.core.verify.Verdict;
import dev.seance.core.verify.Verifier;
import dev.seance.web.api.VerifyApiTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Security headers on every response, and the per-client limits with the default of 10 per minute. */
@SpringBootTest(properties = {"seance.llm.api-key=", "seance.runtime-jar=", "seance.rate-limit-per-minute=10"})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class GuardFiltersTest {

    static final String CSP = "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; "
            + "img-src 'self'; font-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'";

    @Autowired
    MockMvc mvc;

    @MockBean
    Verifier verifier;

    @MockBean
    ExplanationService explanations;

    @BeforeEach
    void setUp() {
        when(verifier.verify(anyString(), any())).thenReturn(VerifyApiTest.report(Verdict.PASSED, "ok"));
        when(explanations.explain(any())).thenReturn(new ExplanationResult.Unavailable());
        when(verifier.verifyMutant(anyString(), any(), any()))
                .thenReturn(VerifyApiTest.report(Verdict.FAILED, "caught"));
    }

    @Test
    void hauntAndVerifyShareOneBucket() throws Exception {
        String source = sourceBody(sample("payroll"));
        for (int i = 0; i < 5; i++) {
            assertThat(mvc.perform(postJson("/api/verify", source, "203.0.113.70", null)).andReturn()
                    .getResponse().getStatus()).isEqualTo(200);
            assertThat(mvc.perform(postJson("/api/haunt", source, "203.0.113.70", null)).andReturn()
                    .getResponse().getStatus()).isEqualTo(200);
        }
        MvcResult haunt = mvc.perform(postJson("/api/haunt", source, "203.0.113.70", null)).andReturn();
        assertThat(haunt.getResponse().getStatus()).isEqualTo(429);
        assertThat(haunt.getResponse().getHeader("Retry-After")).isNotBlank();
        assertThat(mvc.perform(postJson("/api/verify", source, "203.0.113.70", null)).andReturn()
                .getResponse().getStatus()).isEqualTo(429);
    }

    static MockHttpServletRequestBuilder postJson(String path, String json, String peer, String forwarded) {
        MockHttpServletRequestBuilder b = post(path).contentType(MediaType.APPLICATION_JSON).content(json)
                .with(r -> {
                    r.setRemoteAddr(peer);
                    return r;
                });
        return forwarded == null ? b : b.header("X-Forwarded-For", forwarded);
    }

    static void assertSecurityHeaders(MvcResult result) {
        assertThat(result.getResponse().getHeader("Content-Security-Policy")).isEqualTo(CSP);
        assertThat(result.getResponse().getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(result.getResponse().getHeader("Referrer-Policy")).isEqualTo("no-referrer");
    }

    @Test
    void headersAreOnPagesErrorsAndFilterWrittenResponses() throws Exception {
        assertSecurityHeaders(mvc.perform(get("/index.html")).andReturn());
        assertSecurityHeaders(mvc.perform(get("/api/health")).andReturn());
        MvcResult missing = mvc.perform(get("/api/nope")).andReturn();
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        assertSecurityHeaders(missing);
        MvcResult tooLarge = mvc.perform(post("/api/translate").contentType(MediaType.APPLICATION_JSON)
                .content(new byte[140_000])).andReturn();
        assertThat(tooLarge.getResponse().getStatus()).isEqualTo(413);
        assertSecurityHeaders(tooLarge);
        MvcResult limited = null;
        for (int i = 0; i < 11; i++) {
            limited = mvc.perform(postJson("/api/verify", sourceBody("X"), "198.51.100.4", null)).andReturn();
        }
        assertThat(limited.getResponse().getStatus()).isEqualTo(429);
        assertSecurityHeaders(limited);
    }

    @Test
    void theEleventhVerifyGets429WithRetryAfterAndAnErrorBody() throws Exception {
        for (int i = 0; i < 10; i++) {
            assertThat(mvc.perform(postJson("/api/verify", sourceBody("X"), "203.0.113.1", null)).andReturn()
                    .getResponse().getStatus()).isEqualTo(200);
        }
        MvcResult eleventh = mvc.perform(postJson("/api/verify", sourceBody("X"), "203.0.113.1", null)).andReturn();
        assertThat(eleventh.getResponse().getStatus()).isEqualTo(429);
        long retry = Long.parseLong(eleventh.getResponse().getHeader("Retry-After"));
        assertThat(retry).isBetween(1L, 60L);
        assertThat(assertErrorBody(eleventh).get("error").textValue())
                .isEqualTo("Too many requests. Please wait " + retry + " seconds.");
        // Another client is not affected.
        assertThat(mvc.perform(postJson("/api/verify", sourceBody("X"), "203.0.113.2", null)).andReturn()
                .getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void explainIsCountedSeparatelyAndTranslateIsNotLimited() throws Exception {
        for (int i = 0; i < 10; i++) {
            mvc.perform(postJson("/api/verify", sourceBody("X"), "203.0.113.5", null)).andReturn();
        }
        String program = sample("payroll").replace("PAYROLL.", "LIMITS.");
        for (int i = 0; i < 10; i++) {
            assertThat(mvc.perform(postJson("/api/explain", sourceBody(program), "203.0.113.5", null)).andReturn()
                    .getResponse().getStatus()).isEqualTo(200);
        }
        assertThat(mvc.perform(postJson("/api/explain", sourceBody(program), "203.0.113.5", null)).andReturn()
                .getResponse().getStatus()).isEqualTo(429);
        for (int i = 0; i < 15; i++) {
            assertThat(mvc.perform(postJson("/api/translate", sourceBody(program), "203.0.113.5", null)).andReturn()
                    .getResponse().getStatus()).isEqualTo(200);
        }
    }

    @Test
    void clientsBehindAPrivateProxyAreToldApartByForwardedFor() throws Exception {
        for (int i = 0; i < 10; i++) {
            mvc.perform(postJson("/api/verify", sourceBody("X"), "172.18.0.3", "198.51.100.10")).andReturn();
        }
        assertThat(mvc.perform(postJson("/api/verify", sourceBody("X"), "172.18.0.3", "198.51.100.10")).andReturn()
                .getResponse().getStatus()).isEqualTo(429);
        assertThat(mvc.perform(postJson("/api/verify", sourceBody("X"), "172.18.0.3", "198.51.100.11")).andReturn()
                .getResponse().getStatus()).isEqualTo(200);
        // A public peer cannot pick its own identity with the header.
        for (int i = 0; i < 10; i++) {
            mvc.perform(postJson("/api/verify", sourceBody("X"), "203.0.113.50", "10.0.0." + i)).andReturn();
        }
        assertThat(mvc.perform(postJson("/api/verify", sourceBody("X"), "203.0.113.50", "10.0.0.99")).andReturn()
                .getResponse().getStatus()).isEqualTo(429);
    }
}
