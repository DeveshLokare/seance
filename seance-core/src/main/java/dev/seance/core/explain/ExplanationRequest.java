package dev.seance.core.explain;

import dev.seance.core.TranslationResult;
import dev.seance.core.ast.Paragraph;
import dev.seance.core.parser.FrontEnd;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.SequencedMap;

/**
 * What an {@link ExplanationService} explains: the COBOL source, the generated Java, the COBOL-to-Java name
 * map (in name-map order), and the program's paragraph names (in source order).
 */
public record ExplanationRequest(String cobolSource, String javaSource, SequencedMap<String, String> nameMap,
                                 List<String> paragraphNames) {

    public ExplanationRequest {
        Objects.requireNonNull(cobolSource, "cobolSource");
        Objects.requireNonNull(javaSource, "javaSource");
        nameMap = Collections.unmodifiableSequencedMap(new LinkedHashMap<>(nameMap));
        paragraphNames = List.copyOf(paragraphNames);
    }

    /** Builds the request from a successful translation; paragraph names come from {@link FrontEnd#parse}. */
    public static ExplanationRequest of(String cobolSource, TranslationResult translation) {
        List<String> paragraphs = new FrontEnd().parse(cobolSource).paragraphs().stream()
                .map(Paragraph::name)
                .toList();
        return new ExplanationRequest(cobolSource, translation.javaSource(), translation.nameMap(), paragraphs);
    }
}
