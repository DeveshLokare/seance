package dev.seance.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** The static UI: served with the right types, CSP-compatible, no unsafe DOM APIs, no other origins. */
@SpringBootTest(properties = {"seance.llm.api-key=", "seance.runtime-jar=", "seance.rate-limit-per-minute=10000"})
@AutoConfigureMockMvc
class StaticAssetsTest {

    static final Path STATIC = Path.of("src/main/resources/static");

    @Autowired
    MockMvc mvc;

    static String file(String name) throws IOException {
        return Files.readString(STATIC.resolve(name), StandardCharsets.UTF_8);
    }

    @Test
    void assetsAreServedWithTheirContentTypes() throws Exception {
        MvcResult index = mvc.perform(get("/")).andReturn();
        assertThat(index.getResponse().getStatus()).isEqualTo(200);
        // "/" forwards to index.html in MockMvc; follow it.
        String forwarded = index.getResponse().getForwardedUrl();
        if (forwarded != null) {
            index = mvc.perform(get("/" + forwarded.replaceFirst("^/", ""))).andReturn();
        }
        assertThat(index.getResponse().getContentType()).startsWith("text/html");
        assertThat(mvc.perform(get("/app.js")).andReturn().getResponse().getContentType())
                .matches("(text|application)/javascript.*");
        assertThat(mvc.perform(get("/styles.css")).andReturn().getResponse().getContentType())
                .startsWith("text/css");
    }

    @Test
    void indexHasNoInlineScriptsStylesOrHandlers() throws IOException {
        String html = file("index.html");
        Matcher scripts = Pattern.compile("<script\\b([^>]*)>").matcher(html);
        int count = 0;
        while (scripts.find()) {
            assertThat(scripts.group(1)).contains("src=");
            count++;
        }
        assertThat(count).isEqualTo(1);
        assertThat(html).contains("<script type=\"module\" src=\"app.js\"></script>");
        assertThat(html).doesNotContainPattern("\\sstyle\\s*=");
        assertThat(html).doesNotContainPattern("(?i)\\son[a-z]+\\s*=");
        assertThat(html).doesNotContain("<style");
    }

    @Test
    void appJsUsesNoUnsafeDomApis() throws IOException {
        String js = file("app.js");
        for (String unsafe : List.of("innerHTML", "outerHTML", "insertAdjacentHTML", "document.write", "eval(",
                "new Function", "setAttribute('style'", "setAttribute(\"style\"", "cssText")) {
            assertThat(js).as(unsafe).doesNotContain(unsafe);
        }
    }

    @Test
    void noStaticFileReferencesAnotherOrigin() throws IOException {
        try (Stream<Path> files = Files.walk(STATIC)) {
            for (Path p : files.filter(Files::isRegularFile).toList()) {
                String text = Files.readString(p, StandardCharsets.UTF_8)
                        // The SVG namespace is an identifier, not a request.
                        .replace("xmlns=\"http://www.w3.org/2000/svg\"", "");
                assertThat(text).as(p.toString()).doesNotContain("http://", "https://");
                assertThat(text).as(p.toString()).doesNotContainPattern("(src|href|url)\\s*[=(]\\s*[\"']?//");
                assertThat(text).as(p.toString()).doesNotContainPattern("@import");
            }
        }
    }

    @Test
    void faviconIsAPlainSameOriginSvg() throws Exception {
        MvcResult icon = mvc.perform(get("/favicon.svg")).andReturn();
        assertThat(icon.getResponse().getStatus()).isEqualTo(200);
        assertThat(icon.getResponse().getContentType()).startsWith("image/svg+xml");
        String svg = file("favicon.svg");
        assertThat(svg).contains("viewBox=\"0 0 32 32\"").doesNotContain("<script", "href=", "style=", "<image");
        assertThat(file("index.html")).contains("<link rel=\"icon\" href=\"favicon.svg\" type=\"image/svg+xml\">");
    }

    @Test
    void motionIsShortAndRespectsReducedMotion() throws IOException {
        String css = file("styles.css");
        assertThat(css).containsPattern("@media \\(prefers-reduced-motion: reduce\\)\\s*\\{[^}]*animation: none");
        Matcher durations = Pattern.compile("animation:[^;]*?([0-9.]+)s").matcher(css);
        int found = 0;
        while (durations.find()) {
            assertThat(Double.parseDouble(durations.group(1))).as(durations.group()).isLessThanOrEqualTo(2.0);
            found++;
        }
        assertThat(found).isPositive();
        assertThat(css).contains("animation: flicker 1.6s");
        assertThat(css).contains("outline: 3px solid var(--focus)");
    }

    @Test
    void everyControlHasALabelAndThereIsALiveRegion() throws IOException {
        String html = file("index.html");
        Matcher controls = Pattern.compile("<(button|select|textarea)\\b([^>]*)>").matcher(html);
        int count = 0;
        while (controls.find()) {
            String attributes = controls.group(2);
            Matcher id = Pattern.compile("id=\"([^\"]+)\"").matcher(attributes);
            boolean labelled = attributes.contains("aria-label=\"")
                    || (id.find() && html.contains("<label for=\"" + id.group(1) + "\">"));
            assertThat(labelled).as(controls.group()).isTrue();
            count++;
        }
        assertThat(count).isGreaterThanOrEqualTo(5);
        assertThat(html).contains("aria-live=\"polite\"");
    }

    @Test
    void tabOrderFollowsTheDom() throws IOException {
        String html = file("index.html");
        int picker = html.indexOf("id=\"sample-select\"");
        int editor = html.indexOf("id=\"cobol\"");
        int summon = html.indexOf("id=\"summon\"");
        int java = html.indexOf("id=\"java-view\"");
        int runs = html.indexOf("id=\"run-count\"");
        int verify = html.indexOf("id=\"verify\"");
        assertThat(List.of(picker, editor, summon, java, runs, verify)).isSorted().doesNotContain(-1);
        assertThat(html).doesNotContainPattern("tabindex=\"[1-9]");
    }

    @Test
    void staticAssetsStayWithinTheBudget() throws IOException {
        long total;
        try (Stream<Path> files = Files.walk(STATIC)) {
            total = files.filter(Files::isRegularFile).mapToLong(p -> p.toFile().length()).sum();
        }
        assertThat(total).isLessThanOrEqualTo(300 * 1024);
    }

    @Test
    void hauntButtonIsLabelledAndSendsOnlySourceAndRuns() throws IOException {
        String html = file("index.html");
        assertThat(html).containsPattern("<button[^>]*id=\"haunt\"[^>]*aria-label=\"Haunt the Java[^\"]+\"[^>]*>Haunt the Java</button>");
        assertThat(html.indexOf("id=\"haunt\"")).isGreaterThan(html.indexOf("id=\"verify\""));
        String js = file("app.js");
        // The one request to /api/haunt; its body is built from the editor text and the run count only.
        Matcher call = Pattern.compile("fetchJson\\(([^;]*'/api/haunt'[^;]*)\\);").matcher(js);
        assertThat(call.find()).isTrue();
        assertThat(call.group(1)).endsWith("{ source, runs }");
        assertThat(call.find()).isFalse();
        assertThat(js).doesNotContainPattern("haunt[^\\n]*java\\s*:");
    }

    @Test
    void fileUploadAndDownloadControlsArePresent() throws IOException {
        String html = file("index.html");
        assertThat(html).containsPattern("<button[^>]*id=\"open-file\"[^>]*aria-label=\"Open .cbl file[^\"]*\"[^>]*>Open .cbl file</button>");
        assertThat(html).contains("<input type=\"file\" id=\"file-input\" accept=\".cbl,.cob,.cobol,.txt\"");
        assertThat(html.indexOf("id=\"open-file\"")).isGreaterThan(html.indexOf("id=\"sample-select\""))
                .isLessThan(html.indexOf("id=\"cobol\""));
        assertThat(html).containsPattern("<button[^>]*id=\"download-java\"[^>]*disabled[^>]*>Download .java</button>");
        assertThat(html).contains("<a href=\"/download/seance-runtime.jar\" download=\"seance-runtime.jar\"");
        assertThat(html).contains("<summary>How to run</summary>", "MIT licensed");
        String js = file("app.js");
        assertThat(js).contains("const MAX_FILE_BYTES = 50 * 1024;", "readAsText(file, 'UTF-8')", "'\\uFFFD'",
                "'\\t'", "URL.createObjectURL(new Blob(", "URL.revokeObjectURL(url)",
                "a.download = `${state.className}.java`", "javac -cp seance-runtime.jar ${name}.java",
                "java -cp seance-runtime.jar:. ${name}", "java -cp \"seance-runtime.jar;.\" ${name}");
        // Size is checked before the file is read.
        assertThat(js.indexOf("file.size > MAX_FILE_BYTES")).isPositive().isLessThan(js.indexOf("reader.readAsText"));
    }

    @Test
    void explanationPanelIsLabelledAndCarriesTheNote() throws IOException {
        String html = file("index.html");
        assertThat(html).contains(">AI-generated<");
        assertThat(html).contains("Explanations by a free model via OpenRouter. Don't paste confidential code.");
        String js = file("app.js");
        assertThat(js).contains("'/api/explain'", "'/api/translate'", "explainSeq", "translateSeq");
    }

    @Test
    void verifyPanelOffersTheRunCountsWithFiftySelected() throws IOException {
        String html = file("index.html");
        int start = html.indexOf("<select id=\"run-count\">");
        String select = html.substring(start, html.indexOf("</select>", start));
        Matcher options = Pattern.compile("<option value=\"(\\d+)\"( selected)?>").matcher(select);
        List<String> values = new java.util.ArrayList<>();
        String selected = null;
        while (options.find()) {
            values.add(options.group(1));
            if (options.group(2) != null) {
                selected = options.group(1);
            }
        }
        assertThat(values).containsExactly("10", "50", "100", "200");
        assertThat(selected).isEqualTo("50");
        assertThat(html).containsPattern("<button[^>]*id=\"verify\"[^>]*aria-label=\"Verify[^\"]+\"");
        assertThat(html).contains("<label for=\"run-count\">Runs</label>");
    }
}
