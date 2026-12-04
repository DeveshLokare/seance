package dev.seance.web.api;

import dev.seance.web.service.SampleCatalog;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** {@code GET /api/samples} and {@code GET /api/samples/{id}}. */
@RestController
public class SampleController {

    private final SampleCatalog catalog;

    public SampleController(SampleCatalog catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/api/samples")
    public List<SampleSummary> list() {
        return catalog.list();
    }

    @GetMapping("/api/samples/{id}")
    public SampleSource source(@PathVariable("id") String id) {
        if (!SampleCatalog.SAMPLE_ID.matcher(id).matches()) {
            throw new SampleNotFoundException(ErrorResponses.NOT_FOUND);
        }
        return catalog.source(id).orElseThrow(() -> new SampleNotFoundException("No sample named " + id));
    }
}
