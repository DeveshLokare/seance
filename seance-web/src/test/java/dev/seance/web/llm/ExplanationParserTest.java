package dev.seance.web.llm;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.explain.Explanation;
import dev.seance.core.explain.ExplanationRequest;
import dev.seance.core.explain.ExplanationResult;
import java.util.LinkedHashMap;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExplanationParserTest {

    static final ExplanationRequest REQUEST = request();

    static ExplanationRequest request() {
        LinkedHashMap<String, String> names = new LinkedHashMap<>();
        names.put("WS-HRS", "wsHrs");
        names.put("WS-RATE", "wsRate");
        names.put("MAIN-PARA", "mainPara");
        names.put("CALC-PAY", "calcPay");
        return new ExplanationRequest("cobol", "java", names, List.of("MAIN-PARA", "CALC-PAY"));
    }

    static final String GOOD = """
            {"summary": "Computes pay.",
             "paragraphs": [{"name": "MAIN-PARA", "explanation": "Reads hours."},
                            {"name": "calc-pay", "explanation": "Multiplies."}],
             "nameSuggestions": {"WS-HRS": "hoursWorked", "ws-rate": "hourlyRate"}}""";

    private static Explanation explained(String content) {
        ExplanationResult result = new ExplanationParser().parse(content, REQUEST);
        assertThat(result).isInstanceOf(ExplanationResult.Explained.class);
        Explanation e = ((ExplanationResult.Explained) result).explanation();
        assertThat(ExplanationLimits.satisfies(e)).isTrue();
        assertThat(ExplanationLimits.groundedIn(e, REQUEST)).isTrue();
        return e;
    }

    private static void unavailable(String content) {
        assertThat(new ExplanationParser().parse(content, REQUEST)).isInstanceOf(ExplanationResult.Unavailable.class);
    }

    @Test
    void goodReplyUsesTheProgramSpelling() {
        Explanation e = explained(GOOD);
        assertThat(e.summary()).isEqualTo("Computes pay.");
        assertThat(e.paragraphs()).containsExactly(new Explanation.Paragraph("MAIN-PARA", "Reads hours."),
                new Explanation.Paragraph("CALC-PAY", "Multiplies."));
        assertThat(e.nameSuggestions()).containsExactly(java.util.Map.entry("WS-HRS", "hoursWorked"),
                java.util.Map.entry("WS-RATE", "hourlyRate"));
    }

    @Test
    void thinkBlocksAreRemoved() {
        assertThat(explained("<think>{\"summary\": \"wrong\"}</think>\n" + GOOD).summary()).isEqualTo("Computes pay.");
        assertThat(explained("<THINK>a\nb</Think>" + GOOD).summary()).isEqualTo("Computes pay.");
    }

    @Test
    void unmatchedClosingThinkDropsEverythingBeforeIt() {
        assertThat(explained("reasoning {\"summary\": \"wrong\"} more</think>" + GOOD).summary())
                .isEqualTo("Computes pay.");
    }

    @Test
    void fencedJsonAndSurroundingTextAreAccepted() {
        assertThat(explained("Here you go:\n```json\n" + GOOD + "\n```\nHope it helps {").summary())
                .isEqualTo("Computes pay.");
    }

    @Test
    void bracesInsideStringsDoNotConfuseTheScan() {
        Explanation e = explained("{\"summary\": \"Uses { and } and \\\" quotes\", \"paragraphs\": []}");
        assertThat(e.summary()).isEqualTo("Uses { and } and \" quotes");
    }

    @Test
    void strayBraceBeforeTheObjectIsSkipped() {
        assertThat(explained("Note { this is prose. " + GOOD).summary()).isEqualTo("Computes pay.");
    }

    @Test
    void duplicateAndUnknownNamesAreDropped() {
        Explanation e = explained("""
                {"summary": "S", "paragraphs": [
                  {"name": "MAIN-PARA", "explanation": "first"},
                  {"name": "main-para", "explanation": "second"},
                  {"name": "NO-SUCH", "explanation": "x"},
                  {"name": 5, "explanation": "x"},
                  "not an object"],
                 "nameSuggestions": {"WS-HRS": "a", "ws-hrs": "b", "UNKNOWN": "c", "WS-RATE": "  ", "CALC-PAY": 3}}""");
        assertThat(e.paragraphs()).containsExactly(new Explanation.Paragraph("MAIN-PARA", "first"));
        assertThat(e.nameSuggestions()).containsExactly(java.util.Map.entry("WS-HRS", "a"));
    }

    @Test
    void tooManyEntriesAreDropped() {
        List<String> paragraphNames = new java.util.ArrayList<>();
        LinkedHashMap<String, String> names = new LinkedHashMap<>();
        StringBuilder paragraphs = new StringBuilder();
        StringBuilder suggestions = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            paragraphNames.add("P" + i);
            names.put("N" + i, "n" + i);
            paragraphs.append(i == 0 ? "" : ",").append("{\"name\":\"P").append(i).append("\",\"explanation\":\"e\"}");
            suggestions.append(i == 0 ? "" : ",").append("\"N").append(i).append("\":\"v\"");
        }
        ExplanationRequest big = new ExplanationRequest("c", "j", names, paragraphNames);
        ExplanationResult result = new ExplanationParser().parse("{\"summary\":\"S\",\"paragraphs\":[" + paragraphs
                + "],\"nameSuggestions\":{" + suggestions + "}}", big);
        Explanation e = ((ExplanationResult.Explained) result).explanation();
        assertThat(e.paragraphs()).hasSize(100);
        assertThat(e.nameSuggestions()).hasSize(200);
        assertThat(ExplanationLimits.satisfies(e)).isTrue();
    }

    @Test
    void longFieldsAreTruncated() {
        Explanation e = explained("{\"summary\": \"" + "s".repeat(5000) + "\", \"paragraphs\": [{\"name\": \"MAIN-PARA\", "
                + "\"explanation\": \"" + "x".repeat(3000) + "\"}], \"nameSuggestions\": {\"WS-HRS\": \""
                + "v".repeat(100) + "\"}}");
        assertThat(e.summary()).hasSize(2000);
        assertThat(e.paragraphs().get(0).explanation()).hasSize(1000);
        assertThat(e.nameSuggestions().get("WS-HRS")).hasSize(64);
    }

    @Test
    void truncationNeverSplitsASurrogatePairAndReplacesLoneOnes() {
        String candle = "\uD83D\uDD6F";
        assertThat(ExplanationLimits.truncate("a" + candle, 2)).isEqualTo("a");
        assertThat(ExplanationLimits.truncate("a" + candle, 3)).isEqualTo("a" + candle);
        assertThat(ExplanationLimits.truncate("  x  ", 10)).isEqualTo("x");
        assertThat(ExplanationLimits.truncate("a\uD800b", 10)).isEqualTo("a\uFFFDb");
        Explanation e = explained("{\"summary\": \"lone \\ud800 here\"}");
        assertThat(e.summary()).isEqualTo("lone \uFFFD here");
    }

    @Test
    void missingOrBlankSummaryOrNoJsonIsUnavailable() {
        unavailable("{\"paragraphs\": []}");
        unavailable("{\"summary\": \"   \"}");
        unavailable("{\"summary\": 42}");
        unavailable("I cannot help with that.");
        unavailable("");
        unavailable(null);
        unavailable("[{\"summary\": \"in an array\"}]".replace("[", "").replace("]", "").replace("{", "("));
        unavailable("{\"summary\": \"truncated");
    }

    @Test
    void onlyTwentyStartingPointsAreTried() {
        unavailable("{ ".repeat(25) + GOOD);
        assertThat(explained("{x} ".repeat(19) + GOOD).summary()).isEqualTo("Computes pay.");
    }

    @Test
    void wrongTypesForListsAreIgnored() {
        Explanation e = explained("{\"summary\": \"S\", \"paragraphs\": {\"a\": 1}, \"nameSuggestions\": [1, 2]}");
        assertThat(e.paragraphs()).isEmpty();
        assertThat(e.nameSuggestions()).isEmpty();
    }
}
