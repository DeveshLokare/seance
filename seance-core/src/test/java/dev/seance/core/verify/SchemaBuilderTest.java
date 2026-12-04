package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.RepoPaths;
import dev.seance.core.parser.FrontEnd;
import dev.seance.core.semantic.Validator;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The alphanumeric literals that {@link SchemaBuilder} collects from conditions. */
class SchemaBuilderTest {

    private static final List<String> DATA = List.of(
            "       77 X PIC X.",
            "       77 Y PIC X(3).",
            "       77 Z PIC X(5).",
            "       77 I PIC 9(2).");

    /** A program with the items of {@link #DATA} and the given procedure lines (without the 7-column indent). */
    private static InputSchema schema(String... procedure) {
        List<String> lines = new ArrayList<>(List.of(
                "       IDENTIFICATION DIVISION.",
                "       PROGRAM-ID. LITS.",
                "       DATA DIVISION.",
                "       WORKING-STORAGE SECTION."));
        lines.addAll(DATA);
        lines.add("       PROCEDURE DIVISION.");
        for (String line : procedure) {
            lines.add("       " + line);
        }
        String source = String.join("\n", lines) + "\n";
        return new InputGenerator().schema(new Validator().validate(new FrontEnd().parse(source)));
    }

    @Test
    void anIfComparisonInEitherOperandOrder() {
        InputSchema s = schema(
                "MAIN-PARA.",
                "    ACCEPT X.",
                "    IF X = 'A' DISPLAY 'ONE' END-IF.",
                "    IF 'B' = X DISPLAY 'TWO' END-IF.",
                "    STOP RUN.");
        assertThat(s.literals()).containsExactly(Map.entry("X", List.of("A", "B")));
    }

    @Test
    void notEqualAndTheWordedOperators() {
        InputSchema s = schema(
                "MAIN-PARA.",
                "    IF X NOT = 'A' DISPLAY 'ONE' END-IF.",
                "    IF X IS NOT EQUAL TO 'B' DISPLAY 'TWO' END-IF.",
                "    IF 'C' GREATER THAN X DISPLAY 'THREE' END-IF.",
                "    IF X <= 'D' DISPLAY 'FOUR' END-IF.",
                "    STOP RUN.");
        assertThat(s.literalsFor("X")).containsExactly("A", "B", "C", "D");
    }

    @Test
    void outOfLineAndInlinePerformUntil() {
        InputSchema s = schema(
                "MAIN-PARA.",
                "    PERFORM ASK UNTIL X = 'N' OR X = 'n'.",
                "    PERFORM UNTIL 'Q' = Y",
                "        ACCEPT Y",
                "    END-PERFORM.",
                "    STOP RUN.",
                "ASK.",
                "    ACCEPT X.");
        assertThat(s.literalsFor("X")).containsExactly("N", "n");
        assertThat(s.literalsFor("Y")).containsExactly("Q");
    }

    @Test
    void outOfLineAndInlinePerformVarying() {
        InputSchema s = schema(
                "MAIN-PARA.",
                "    PERFORM ASK VARYING I FROM 1 BY 1 UNTIL I > 5 OR X = 'S'.",
                "    PERFORM VARYING I FROM 1 BY 1 UNTIL Y NOT = 'GO'",
                "        ACCEPT Y",
                "    END-PERFORM.",
                "    STOP RUN.",
                "ASK.",
                "    ACCEPT X.");
        assertThat(s.literalsFor("X")).containsExactly("S");
        assertThat(s.literalsFor("Y")).containsExactly("GO");
    }

    @Test
    void nestedAndOrNotAndParentheses() {
        InputSchema s = schema(
                "MAIN-PARA.",
                "    IF NOT (X = 'A' AND (Y = 'BB' OR NOT 'C' < X))",
                "        DISPLAY 'ONE'",
                "    END-IF.",
                "    STOP RUN.");
        assertThat(s.literalsFor("X")).containsExactly("A", "C");
        assertThat(s.literalsFor("Y")).containsExactly("BB");
    }

    @Test
    void conditionsInsideIfBranchesAndInlineLoopsAreFound() {
        InputSchema s = schema(
                "MAIN-PARA.",
                "    IF I > 1",
                "        DISPLAY 'BIG'",
                "    ELSE",
                "        PERFORM 2 TIMES",
                "            IF Z = 'DEEP' DISPLAY 'D' END-IF",
                "        END-PERFORM",
                "    END-IF.",
                "    STOP RUN.");
        assertThat(s.literalsFor("Z")).containsExactly("DEEP");
    }

    @Test
    void literalsKeepTheirExactTextEvenWhenLongerThanTheField() {
        InputSchema s = schema(
                "MAIN-PARA.",
                "    IF Y = 'LONGER' OR Y = 'ab ' OR Y = 'AB' DISPLAY 'ONE' END-IF.",
                "    STOP RUN.");
        // The schema keeps the literal as written; the generator cuts it to the field length.
        assertThat(s.literalsFor("Y")).containsExactly("LONGER", "ab ", "AB");
    }

    @Test
    void anItemComparedWithSeveralLiteralsKeepsEachOnceInSourceOrder() {
        InputSchema s = schema(
                "MAIN-PARA.",
                "    IF Z = 'B' OR Z = 'A' DISPLAY 'ONE' END-IF.",
                "    IF Z = 'A' OR 'C' = Z DISPLAY 'TWO' END-IF.",
                "    STOP RUN.");
        assertThat(s.literalsFor("Z")).containsExactly("B", "A", "C");
    }

    @Test
    void atMostSixteenLiteralsPerItem() {
        List<String> procedure = new ArrayList<>(List.of("MAIN-PARA."));
        for (int i = 0; i < 20; i++) {
            procedure.add("    IF Y = 'L" + (char) ('A' + i) + "' DISPLAY 'HIT' END-IF.");
        }
        procedure.add("    IF X = 'Q' DISPLAY 'X' END-IF.");
        procedure.add("    STOP RUN.");
        InputSchema s = schema(procedure.toArray(String[]::new));
        assertThat(s.literalsFor("Y")).hasSize(SchemaBuilder.MAX_LITERALS_PER_ITEM).startsWith("LA", "LB")
                .endsWith("LP");
        assertThat(s.literalsFor("X")).containsExactly("Q");
    }

    @Test
    void itemToItemFiguresAndNumbersAreNotLiterals() {
        InputSchema s = schema(
                "MAIN-PARA.",
                "    IF X = Y OR X = SPACES OR Y = ZERO OR I = 5",
                "        DISPLAY 'ONE'",
                "    END-IF.",
                "    STOP RUN.");
        assertThat(s.literals()).isEmpty();
        assertThat(s.constants()).isNotEmpty();
    }

    @Test
    void literalsInDisplayAndMoveAreNotCollected() {
        InputSchema s = schema(
                "MAIN-PARA.",
                "    MOVE 'A' TO X.",
                "    DISPLAY 'B' X.",
                "    STOP RUN.");
        assertThat(s.literals()).isEmpty();
    }

    @Test
    void theSamplesAndTheMenuFixture() throws IOException {
        assertThat(schemaOf(RepoPaths.samples().resolve("grade-calculator.cbl")).literals())
                .containsExactly(Map.entry("WS-GRADE", List.of("A", "B", "F")));
        for (String sample : List.of("compound-interest", "payroll", "savings-goal", "simple-interest",
                "tax-calculator")) {
            assertThat(schemaOf(RepoPaths.samples().resolve(sample + ".cbl")).literals()).as(sample).isEmpty();
        }
        assertThat(schemaOf(menuFixture()).literals()).containsExactly(Map.entry("WS-AGAIN", List.of("N", "n")));
    }

    static java.nio.file.Path menuFixture() {
        return RepoPaths.root().resolve("seance-core/src/test/resources/fixtures/simple-interest-menu.cbl");
    }

    private static InputSchema schemaOf(java.nio.file.Path file) throws IOException {
        return new InputGenerator().schema(new Validator().validate(new FrontEnd().parse(Files.readString(file))));
    }
}
