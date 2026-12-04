package dev.seance.core.translate;

import static dev.seance.core.translate.TranslatorTestSupport.run;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Small programs run through the translator, the compiler and the runtime. Every expected output comes
 * from the Verified_Table (see verification/) or from COBOL's control-flow rules.
 */
class StatementExecutionTest {

    private static final List<String> DATA = List.of(
            "77 N PIC 9 VALUE 3.",
            "77 C PIC 99 VALUE 0.",
            "77 S PIC S9 VALUE -3.",
            "77 I PIC 9.",
            "77 J PIC 9.",
            "77 Z PIC 9 VALUE 0.",
            "77 X PIC 99 VALUE 42.",
            "77 T PIC X(5) VALUE 'ABC'.");

    private static String go(String stdin, String... procedure) {
        return run(DATA, stdin, procedure);
    }

    @Test
    void fallThroughRunsParagraphsInSourceOrderAndPerformReturns() {
        assertThat(go("",
                "MAIN-PARA.", "  DISPLAY 'MAIN'", "  PERFORM SUB-ONE", "  DISPLAY 'AFTER'.",
                "SUB-ONE.", "  DISPLAY 'ONE'.",
                "SUB-TWO.", "  DISPLAY 'TWO'.")).isEqualTo("MAIN\nONE\nAFTER\nONE\nTWO\n");
    }

    @Test
    void leadingStatementsRunBeforeTheFirstParagraph() {
        assertThat(go("", "DISPLAY 'LEAD'.", "P1.", "  DISPLAY 'P1'.")).isEqualTo("LEAD\nP1\n");
    }

    @Test
    void stopRunSkipsEverythingAfterIt() {
        assertThat(go("", "P1.", "  DISPLAY 'A'", "  STOP RUN", "  DISPLAY 'B'.", "P2.", "  DISPLAY 'C'."))
                .isEqualTo("A\n");
    }

    @Test
    void gobackInAPerformedParagraphEndsTheProgram() {
        assertThat(go("", "P1.", "  PERFORM P2", "  DISPLAY 'NEVER'.", "P2.", "  DISPLAY 'TWO'", "  GOBACK."))
                .isEqualTo("TWO\n");
    }

    @Test
    void stopRunInsideALoopLeavesTheLoop() {
        assertThat(go("", "P1.", "  PERFORM 5 TIMES", "    DISPLAY 'X'", "    STOP RUN", "  END-PERFORM."))
                .isEqualTo("X\n");
    }

    @Test
    void timesReadsItsCountOnce() {
        assertThat(go("", "P1.", "  PERFORM N TIMES", "    ADD 1 TO C", "    MOVE 9 TO N", "  END-PERFORM",
                "  DISPLAY C.")).isEqualTo("03\n");
    }

    @Test
    void timesWithANegativeOrZeroCountRunsNothing() {
        assertThat(go("", "P1.", "  PERFORM S TIMES", "    ADD 1 TO C", "  END-PERFORM",
                "  PERFORM Z TIMES", "    ADD 1 TO C", "  END-PERFORM", "  PERFORM 0 TIMES", "    ADD 1 TO C",
                "  END-PERFORM", "  DISPLAY C.")).isEqualTo("00\n");
    }

    @Test
    void varyingAppliesTheStoreRulesOnEveryStep() {
        // PIC 9, FROM 1 BY 4: 1, 5, 9, then 13 is stored as 3 and ends the loop (probe N13).
        assertThat(go("", "P1.", "  PERFORM VARYING I FROM 1 BY 4 UNTIL I = 3 OR C > 8", "    ADD 1 TO C",
                "    DISPLAY I", "  END-PERFORM", "  DISPLAY 'END ' I.")).isEqualTo("1\n5\n9\nEND 3\n");
    }

    @Test
    void varyingReadsTheByValueAtEachStep() {
        assertThat(go("", "P1.", "  MOVE 1 TO N", "  PERFORM VARYING I FROM 0 BY N UNTIL I > 5 OR C > 8",
                "    ADD 1 TO C", "    ADD 2 TO N", "    DISPLAY I", "  END-PERFORM.")).isEqualTo("0\n3\n");
    }

    @Test
    void untilTestsBeforeTheFirstPass() {
        assertThat(go("", "P1.", "  PERFORM UNTIL C = 0", "    DISPLAY 'NEVER'", "  END-PERFORM",
                "  DISPLAY 'DONE'.")).isEqualTo("DONE\n");
    }

    @Test
    void nestedLoopsUseSeparateCounters() {
        assertThat(go("", "P1.", "  PERFORM 2 TIMES", "    PERFORM 3 TIMES", "      ADD 1 TO C", "    END-PERFORM",
                "  END-PERFORM", "  DISPLAY C.")).isEqualTo("06\n");
    }

    @Test
    void aFieldNamedLikeALoopCounterIsNotShadowed() {
        // Fields I and J exist; the counters must not touch them.
        assertThat(go("", "P1.", "  MOVE 7 TO I", "  MOVE 8 TO J", "  PERFORM 3 TIMES", "    ADD 1 TO C",
                "  END-PERFORM", "  DISPLAY I J C.")).isEqualTo("7803\n");
    }

    @Test
    void divisionByZeroLeavesTheFieldAndTheProgramCarriesOn() {
        assertThat(go("", "P1.", "  DIVIDE Z INTO X", "  COMPUTE X = 5 / Z", "  DIVIDE X BY Z GIVING C",
                "  DISPLAY X ' ' C ' AFTER'.")).isEqualTo("42 00 AFTER\n");
    }

    @Test
    void divisionInsideAnIfBranchStillGuardsTheStatement() {
        assertThat(go("", "P1.", "  IF X > 0", "    COMPUTE C = X / Z", "    DISPLAY 'IN'", "  END-IF."))
                .isEqualTo("IN\n");
    }

    @Test
    void acceptReadsOneLinePerStatement() {
        assertThat(go("17\nHELLO WORLD\n", "P1.", "  ACCEPT C", "  ACCEPT T", "  DISPLAY C '|' T '|'."))
                .isEqualTo("17|HELLO|\n");
    }

    @Test
    void conditionsChooseTheSameBranchAsCobol() {
        assertThat(go("", "P1.", "  IF T = 'ABC' AND X > 41 DISPLAY 'Y' ELSE DISPLAY 'N' END-IF",
                "  IF T = 'ABD' OR NOT X = 42 DISPLAY 'Y' ELSE DISPLAY 'N' END-IF",
                "  IF S IS NEGATIVE AND S < -2", "    DISPLAY 'Y' ELSE DISPLAY 'N' END-IF.")).isEqualTo("Y\nN\nY\n");
    }

    @Test
    void roundedStoresRoundAndPlainStoresTruncate() {
        List<String> data = List.of("77 A PIC 9V9.", "77 B PIC 9V9.");
        assertThat(run(data, "", "P1.", "  COMPUTE A ROUNDED = 2 / 3", "  COMPUTE B = 2 / 3", "  DISPLAY A ' ' B."))
                .isEqualTo("0.7 0.6\n");
    }
}
