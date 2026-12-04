package dev.seance.web.api;

import com.fasterxml.jackson.databind.JsonNode;
import dev.seance.web.service.ExplainService;
import dev.seance.web.service.SourceGuard;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** {@code POST /api/explain}: a plain-English explanation, labelled AI-generated in the UI. */
@RestController
public class ExplainController {

    private final ExplainService service;

    public ExplainController(ExplainService service) {
        this.service = service;
    }

    @PostMapping(path = "/api/explain", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ExplainResponse explain(@RequestBody JsonNode body) {
        String source = RequestReader.source(body);
        SourceGuard.check(source);
        return service.explain(source);
    }
}
