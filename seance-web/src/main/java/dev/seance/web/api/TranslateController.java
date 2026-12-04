package dev.seance.web.api;

import com.fasterxml.jackson.databind.JsonNode;
import dev.seance.core.Seance;
import dev.seance.core.TranslationResult;
import dev.seance.web.service.SourceGuard;
import dev.seance.web.service.SourceLog;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** {@code POST /api/translate}: COBOL in, Java out, or a 422 locating the error. */
@RestController
public class TranslateController {

    private static final Logger LOG = LoggerFactory.getLogger(TranslateController.class);

    /** {@code names} keeps the order of the core's name map. */
    public record TranslateResponse(String java, String className, List<String> warnings, Map<String, String> names) {
        public static TranslateResponse of(TranslationResult result) {
            return new TranslateResponse(result.javaSource(), result.className(), result.warnings(),
                    new LinkedHashMap<>(result.nameMap()));
        }
    }

    @PostMapping(path = "/api/translate", consumes = MediaType.APPLICATION_JSON_VALUE)
    public TranslateResponse translate(@RequestBody JsonNode body) {
        String source = RequestReader.source(body);
        SourceGuard.check(source);
        LOG.info("translate {}", SourceLog.describe(source));
        return TranslateResponse.of(Seance.translate(source));
    }
}
