package dev.seance.web.llm;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.TieredTries;
import dev.seance.core.explain.Explanation;
import dev.seance.core.explain.ExplanationRequest;
import dev.seance.core.explain.ExplanationResult;
import dev.seance.core.gen.TextArbitraries;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;

/** Property 3 of the web-app spec: the Explanation_Parser is total and bounded. No Spring context. */
class ExplanationParserProperties {

    private static final ExplanationRequest REQUEST = ExplanationParserTest.REQUEST;

    static final List<String> EDGES = List.of(
            "",
            "<think>",
            "<think>{\"summary\":\"x\"}",
            "</think>{\"summary\":\"after\"}",
            "```json\n{\"summary\":\"fenced\"}\n```",
            "{\"summary\":{\"summary\":{\"summary\":\"nested\"}}}",
            "{\"summary\":\"truncated",
            "{\"summary\":\"a\",\"summary\":\"b\"}",
            "{".repeat(30) + "}".repeat(30),
            "{".repeat(5000),
            "[".repeat(3000) + "]".repeat(3000),
            "{\"summary\":\"" + "x".repeat(10_000) + "\",\"paragraphs\":[{\"name\":\"MAIN-PARA\",\"explanation\":\""
                    + "y".repeat(5000) + "\"}],\"nameSuggestions\":{\"WS-HRS\":\"" + "z".repeat(500) + "\"}}",
            "{\"summary\":\"\\ud800\\udc00\\ud800\",\"nameSuggestions\":{\"WS-HRS\":\"\\udfff\"}}",
            "\uD800{\"summary\":\"lone surrogate before\"}\uDC00");

    /** Fragments that make random text look like model output. */
    static final List<String> PIECES = List.of("{", "}", "\"", "\\", ":", ",", "[", "]", "<think>", "</think>",
            "```", "\n", "\"summary\"", "\"paragraphs\"", "\"nameSuggestions\"", "\"name\"", "\"explanation\"",
            "\"MAIN-PARA\"", "\"calc-pay\"", "\"WS-HRS\"", "\"x\"", "null", "1", "true", "\\u0000", "\\ud800");

    @Provide
    Arbitrary<String> contents() {
        Arbitrary<String> pieces = Arbitraries.of(PIECES).list().ofMaxSize(80).map(l -> String.join("", l));
        Arbitrary<String> wrapped = Combinators.combine(TextArbitraries.arbitraryText(), Arbitraries.of(EDGES))
                .as((noise, edge) -> noise.substring(0, Math.min(noise.length(), 200)) + edge);
        return Arbitraries.frequencyOf(
                Tuple.of(3, TextArbitraries.arbitraryText()),
                Tuple.of(4, pieces),
                Tuple.of(2, Arbitraries.of(EDGES)),
                Tuple.of(2, wrapped));
    }

    // Feature: web-app, Property 3: Explanation parsing is total and bounded
    @Property
    @TieredTries(100)
    void parsingIsTotalAndBounded(@ForAll("contents") String content) {
        ExplanationResult result = new ExplanationParser().parse(content, REQUEST);
        assertThat(result).isNotNull();
        if (result instanceof ExplanationResult.Explained(Explanation e)) {
            assertThat(ExplanationLimits.satisfies(e)).as("limits").isTrue();
            assertThat(ExplanationLimits.groundedIn(e, REQUEST)).as("grounded").isTrue();
        } else {
            assertThat(result).isInstanceOf(ExplanationResult.Unavailable.class);
        }
    }
}
