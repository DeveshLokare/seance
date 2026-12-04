package dev.seance.web.api;

import static dev.seance.web.api.ApiTestSupport.body;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import dev.seance.core.verify.CobcRunner;
import dev.seance.core.verify.CobcStatus;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = {"seance.llm.api-key=", "seance.runtime-jar=", "seance.rate-limit-per-minute=10000"})
@AutoConfigureMockMvc
class HealthApiTest {

    @Autowired
    MockMvc mvc;

    @MockBean
    CobcRunner cobcRunner;

    @Test
    void reportsAvailableCobcWithVersion() throws Exception {
        when(cobcRunner.status()).thenReturn(new CobcStatus(true, Optional.of(Path.of("cobc")),
                Optional.of("cobc (GnuCOBOL) 3.2.0"), ""));
        MvcResult result = mvc.perform(get("/api/health")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode body = body(result);
        assertThat(body.get("status").textValue()).isEqualTo("UP");
        assertThat(body.get("cobcAvailable").booleanValue()).isTrue();
        assertThat(body.get("cobcVersion").textValue()).isEqualTo("cobc (GnuCOBOL) 3.2.0");
        verify(cobcRunner).status();
        verifyNoMoreInteractions(cobcRunner);
    }

    @Test
    void reportsUnavailableCobcWithStatus200() throws Exception {
        when(cobcRunner.status()).thenReturn(new CobcStatus(false, Optional.empty(), Optional.empty(),
                "GnuCOBOL not found: no cobc on PATH /usr/bin"));
        MvcResult result = mvc.perform(get("/api/health")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode body = body(result);
        assertThat(body.get("status").textValue()).isEqualTo("UP");
        assertThat(body.get("cobcAvailable").booleanValue()).isFalse();
        assertThat(body.get("cobcVersion").isNull()).isTrue();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("/usr/bin");
        verify(cobcRunner).status();
        verifyNoMoreInteractions(cobcRunner);
    }
}
