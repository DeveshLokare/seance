package dev.seance.web.api;

import com.fasterxml.jackson.databind.JsonNode;
import dev.seance.web.service.HauntService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** {@code POST /api/haunt} {@code { source, runs?, seed? }}: verify one mutant of the server's own translation. */
@RestController
public class HauntController {

    private final HauntService service;

    public HauntController(HauntService service) {
        this.service = service;
    }

    @PostMapping(path = "/api/haunt", consumes = MediaType.APPLICATION_JSON_VALUE)
    public VerifyResponse haunt(@RequestBody JsonNode body) {
        return service.haunt(body);
    }
}
