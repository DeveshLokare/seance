package dev.seance.web;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.Seance;
import dev.seance.core.gen.ProgramArbitraries;
import dev.seance.core.print.CobolPrinter;
import dev.seance.core.samples.SampleFiles;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Checks that the emitter's layout fits the UI's line-linking rule ({@code linkJava} in app.js): a
 * {@code // L<n>:} marker starts a link, a blank line or {@code "    }"} ends it.
 */
class LineMarkerLayoutTest {

    private static final Pattern MARKER = Pattern.compile("^\\s*// L(\\d+): ");

    /** A Java port of linkJava: the COBOL line linked to each Java line (0 = none). */
    static int[] cobolOf(List<String> lines) {
        int[] out = new int[lines.size()];
        int current = 0;
        for (int i = 0; i < lines.size(); i++) {
            Matcher m = MARKER.matcher(lines.get(i));
            if (m.find()) {
                current = Integer.parseInt(m.group(1));
            } else if (lines.get(i).isBlank() || lines.get(i).equals("    }")) {
                current = 0;
            }
            out[i] = current;
        }
        return out;
    }

    static Stream<Arguments> programs() {
        List<Arguments> out = new ArrayList<>();
        SampleFiles.cblFiles().forEach(p -> out.add(Arguments.of(SampleFiles.baseName(p), SampleFiles.read(p))));
        for (long seed = 1; seed <= 25; seed++) {
            out.add(Arguments.of("generated-" + seed, new CobolPrinter().print(ProgramArbitraries.program(seed))));
        }
        return out.stream();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("programs")
    void markersFitTheLinkingRule(String name, String cobol) {
        int cobolLines = (int) cobol.lines().count();
        List<String> java = Seance.translate(cobol).javaSource().lines().toList();
        int[] links = cobolOf(java);
        int markers = 0;
        int memberStart = 0;
        for (int i = 0; i < java.size(); i++) {
            String line = java.get(i);
            Matcher m = MARKER.matcher(line);
            if (m.find()) {
                markers++;
                int n = Integer.parseInt(m.group(1));
                assertThat(n).as(name + " marker at Java line " + (i + 1)).isBetween(1, cobolLines);
                assertThat(links[i]).as("a marker links itself").isEqualTo(n);
            }
            if (line.equals("    }")) {
                assertThat(links[i]).as(name + ": closing line " + (i + 1) + " is unlinked").isZero();
            }
            // A link never continues past the end of a member (blank line or "    }").
            if (i > 0 && links[i] != 0 && links[i] == links[i - 1] && !MARKER.matcher(line).find()) {
                assertThat(java.get(i - 1)).isNotBlank().isNotEqualTo("    }");
            }
            if (line.isBlank() || line.equals("    }")) {
                memberStart = i + 1;
            }
        }
        assertThat(markers).as(name + " has markers").isPositive();
        assertThat(memberStart).isPositive();
        // Every method body opened at one indent level is closed by exactly "    }".
        long opened = java.stream().filter(l -> l.matches("^    [a-z].*\\) \\{$")).count();
        long closed = java.stream().filter(l -> l.equals("    }")).count();
        assertThat(closed).as(name + " method closings").isEqualTo(opened);
    }
}
