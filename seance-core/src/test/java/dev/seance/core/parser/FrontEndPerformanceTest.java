package dev.seance.core.parser;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.seance.core.ast.Program;
import dev.seance.core.semantic.Validator;

/** Req 21: FrontEnd + Validator on a valid 1,000-line program take under 500 ms (median of 10 after 5 warm-ups). */
public class FrontEndPerformanceTest {

    public static String thousandLineProgram() {
        List<String> lines = new ArrayList<>(List.of(
                "IDENTIFICATION DIVISION.",
                "PROGRAM-ID. BIG-PROGRAM.",
                "DATA DIVISION.",
                "WORKING-STORAGE SECTION.",
                "01 WS-GROUP.",
                "   05 WS-AMOUNT PIC S9(7)V99 VALUE 0.",
                "   05 WS-RATE PIC 9V9(4) VALUE 0.0525.",
                "   05 WS-NAME PIC X(20) VALUE SPACES.",
                "77 WS-COUNT PIC 9(5) VALUE ZERO.",
                "77 WS-LIMIT PIC 9(5) VALUE 100.",
                "77 WS-TOTAL PIC S9(9)V99 VALUE ZERO.",
                "PROCEDURE DIVISION.",
                "    PERFORM PARA-1.",
                "    STOP RUN."));
        int paragraph = 0;
        while (lines.size() < 1000) {
            paragraph++;
            lines.add("PARA-" + paragraph + ".");
            lines.add("    ADD 1 TO WS-COUNT");
            lines.add("    COMPUTE WS-AMOUNT ROUNDED = (WS-AMOUNT + WS-COUNT) * WS-RATE");
            lines.add("        - WS-COUNT / 3 + 2 ** 2");
            lines.add("    IF WS-COUNT > WS-LIMIT OR (WS-AMOUNT IS NEGATIVE AND NOT");
            lines.add("        WS-NAME = 'DONE')");
            lines.add("        MOVE 'DONE' TO WS-NAME");
            lines.add("    ELSE");
            lines.add("        PERFORM VARYING WS-COUNT FROM 1 BY 1 UNTIL WS-COUNT >= 3");
            lines.add("            ADD WS-AMOUNT TO WS-TOTAL ROUNDED");
            lines.add("        END-PERFORM");
            lines.add("    END-IF");
            lines.add("    DIVIDE 4 INTO WS-TOTAL GIVING WS-AMOUNT ROUNDED");
            lines.add("    DISPLAY 'PARAGRAPH ' WS-COUNT ' TOTAL ' WS-TOTAL");
            lines.add("    PERFORM PARA-" + (paragraph + 1) + ".");
        }
        lines.add("PARA-" + (paragraph + 1) + ".");
        lines.add("    GOBACK.");
        StringBuilder sb = new StringBuilder();
        for (String l : lines) {
            sb.append("       ").append(l).append('\n');
        }
        return sb.toString();
    }

    private static long runOnceNanos(String source) {
        long start = System.nanoTime();
        Program p = new FrontEnd().parse(source);
        new Validator().validate(p);
        return System.nanoTime() - start;
    }

    @Test
    void thousandLineProgramIsFastEnough() {
        String source = thousandLineProgram();
        assertThat(source.lines().count()).isGreaterThanOrEqualTo(1000);
        Program p = new Validator().validate(new FrontEnd().parse(source));
        assertThat(p.paragraphs()).hasSizeGreaterThan(60);

        for (int i = 0; i < 5; i++) {
            runOnceNanos(source);
        }
        long[] runs = new long[10];
        for (int i = 0; i < runs.length; i++) {
            runs[i] = runOnceNanos(source);
        }
        Arrays.sort(runs);
        long medianMillis = (runs[4] + runs[5]) / 2 / 1_000_000;
        assertThat(medianMillis).as("median of 10 runs in ms").isLessThan(500);
    }
}
