package dev.seance.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.SequencedMap;
import java.util.Collections;

/**
 * The result of translating one COBOL program.
 *
 * @param javaSource the generated class
 * @param className  its name (the file is {@code <className>.java})
 * @param nameMap    COBOL name to Java name: elementary items in declaration order, then paragraphs
 * @param warnings   renamed identifiers, VALUE clauses that were truncated, non-ASCII literals
 */
public record TranslationResult(String javaSource, String className, SequencedMap<String, String> nameMap,
                                List<String> warnings) {

    public TranslationResult {
        nameMap = Collections.unmodifiableSequencedMap(new LinkedHashMap<>(nameMap));
        warnings = List.copyOf(warnings);
    }
}
