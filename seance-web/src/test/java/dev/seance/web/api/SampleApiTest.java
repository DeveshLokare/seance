package dev.seance.web.api;

import static dev.seance.web.api.ApiTestSupport.assertErrorBody;
import static dev.seance.web.api.ApiTestSupport.body;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import dev.seance.core.RepoPaths;
import dev.seance.core.samples.SampleFiles;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = {"seance.llm.api-key=", "seance.runtime-jar=", "seance.rate-limit-per-minute=10000"})
@AutoConfigureMockMvc
class SampleApiTest {

    @Autowired
    MockMvc mvc;

    @Test
    void listIsSortedWithTitlesAndDescriptionsFromTheMarkdown() throws Exception {
        MvcResult result = mvc.perform(get("/api/samples")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode list = body(result);
        List<String> ids = new ArrayList<>();
        list.forEach(entry -> ids.add(entry.get("id").textValue()));
        List<String> expected = SampleFiles.cblFiles().stream().map(SampleFiles::baseName).sorted().toList();
        assertThat(ids).isEqualTo(expected).containsAll(SampleFiles.REQUIRED);
        for (JsonNode entry : list) {
            List<String> md = Files.readAllLines(RepoPaths.samples().resolve(entry.get("id").textValue() + ".md"));
            assertThat(entry.get("title").textValue()).isEqualTo(md.get(0).substring(2).strip());
            assertThat(entry.get("description").textValue()).isEqualTo(md.get(1).strip()).isNotBlank();
        }
    }

    @Test
    void sourceLoads() throws Exception {
        MvcResult result = mvc.perform(get("/api/samples/payroll")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode body = body(result);
        assertThat(body.get("id").textValue()).isEqualTo("payroll");
        assertThat(body.get("source").textValue())
                .isEqualTo(SampleFiles.read(RepoPaths.samples().resolve("payroll.cbl")));
    }

    @Test
    void unknownOrInvalidIdGives404() throws Exception {
        MvcResult unknown = mvc.perform(get("/api/samples/no-such-sample")).andReturn();
        assertThat(unknown.getResponse().getStatus()).isEqualTo(404);
        assertThat(assertErrorBody(unknown).get("error").textValue()).isEqualTo("No sample named no-such-sample");

        for (String id : List.of("PAYROLL", "payroll.cbl", "pay_roll", "-payroll", "payroll-", "a--b", "..%2Fx")) {
            MvcResult invalid = mvc.perform(get("/api/samples/" + id)).andReturn();
            assertThat(invalid.getResponse().getStatus()).as(id).isEqualTo(404);
            assertThat(assertErrorBody(invalid).get("error").textValue()).as(id).isEqualTo("Not found");
        }
        MvcResult traversal = mvc.perform(get("/api/samples/../x")).andReturn();
        assertThat(traversal.getResponse().getStatus()).isEqualTo(404);
        assertErrorBody(traversal);
    }
}
