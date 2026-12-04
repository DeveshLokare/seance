package dev.seance.core.explain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.SequencedMap;

/**
 * A plain-English explanation of one program.
 *
 * @param summary         what the program does
 * @param paragraphs      one entry per explained paragraph, in the order given
 * @param nameSuggestions COBOL name to a suggested readable Java name (display only)
 */
public record Explanation(String summary, List<Paragraph> paragraphs, SequencedMap<String, String> nameSuggestions) {

    public Explanation {
        Objects.requireNonNull(summary, "summary");
        paragraphs = List.copyOf(paragraphs);
        nameSuggestions = Collections.unmodifiableSequencedMap(new LinkedHashMap<>(nameSuggestions));
    }

    /** The explanation of one paragraph. */
    public record Paragraph(String name, String explanation) {
        public Paragraph {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(explanation, "explanation");
        }
    }
}
