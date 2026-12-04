package dev.seance.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** WCAG 2.x contrast of the theme tokens in styles.css against both backgrounds. */
class ThemeContrastTest {

    static final List<String> TEXT_TOKENS = List.of("--text", "--muted", "--amber", "--pass", "--fail", "--warn",
            "--kw", "--str", "--com", "--num");
    static final List<String> NON_TEXT_TOKENS = List.of("--focus", "--border");

    static Map<String, String> tokens() throws IOException {
        String css = Files.readString(Path.of("src/main/resources/static/styles.css"), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("(--[a-z0-9-]+):\\s*(#[0-9a-fA-F]{6})\\s*;").matcher(css);
        Map<String, String> out = new LinkedHashMap<>();
        while (m.find()) {
            out.putIfAbsent(m.group(1), m.group(2));
        }
        return out;
    }

    static double luminance(String hex) {
        double[] c = new double[3];
        for (int i = 0; i < 3; i++) {
            double v = Integer.parseInt(hex.substring(1 + 2 * i, 3 + 2 * i), 16) / 255.0;
            c[i] = v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
    }

    static double contrast(String a, String b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    @Test
    void textTokensReach4p5AndFocusAndBorderReach3OnBothBackgrounds() throws IOException {
        Map<String, String> t = tokens();
        StringBuilder report = new StringBuilder();
        for (String token : concat()) {
            assertThat(t).as("token " + token).containsKey(token);
            double onBg = contrast(t.get(token), t.get("--bg"));
            double onPanel = contrast(t.get(token), t.get("--panel"));
            report.append(String.format(Locale.ROOT, "%s %.1f / %.1f%n", token, onBg, onPanel));
            double minimum = TEXT_TOKENS.contains(token) ? 4.5 : 3.0;
            assertThat(onBg).as(token + " on --bg").isGreaterThanOrEqualTo(minimum);
            assertThat(onPanel).as(token + " on --panel").isGreaterThanOrEqualTo(minimum);
        }
        System.out.print(report);
    }

    @Test
    void theStylesheetCommentRecordsTheMeasuredRatios() throws IOException {
        String css = Files.readString(Path.of("src/main/resources/static/styles.css"), StandardCharsets.UTF_8);
        Map<String, String> t = tokens();
        for (String token : concat()) {
            String expected = String.format(Locale.ROOT, "%s %.1f / %.1f", token,
                    contrast(t.get(token), t.get("--bg")), contrast(t.get(token), t.get("--panel")));
            assertThat(css).as("comment for " + token).contains(expected);
        }
    }

    private static List<String> concat() {
        return java.util.stream.Stream.concat(TEXT_TOKENS.stream(), NON_TEXT_TOKENS.stream()).toList();
    }
}
