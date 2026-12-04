package dev.seance.core.semantic;

import static dev.seance.core.semantic.SemanticTestSupport.P;
import static dev.seance.core.semantic.SemanticTestSupport.error;
import static dev.seance.core.semantic.SemanticTestSupport.source;
import static dev.seance.core.semantic.SemanticTestSupport.validate;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import dev.seance.core.UnsupportedFeatureException;

/**
 * A division inside a condition is allowed only by a single non-zero numeric literal (probes N20 to N20d:
 * GnuCOBOL's result for a zero divisor there is inconsistent). The check is syntactic; the error points at
 * the divisor, because the AST keeps no position for the "/" itself.
 */
class ConditionDivisionTest {

    private static final String MESSAGE_PART = "Division by a variable, an expression or zero inside a condition is not supported";

    /** Expects the rejection at the first occurrence of {@code at} in the first procedure line. */
    private static void rejected(String firstLine, String at, String... more) {
        String[] procedure = new String[more.length + 1];
        procedure[0] = firstLine;
        System.arraycopy(more, 0, procedure, 1, more.length);
        UnsupportedFeatureException e = error(source(procedure), UnsupportedFeatureException.class, P,
                8 + firstLine.indexOf(at));
        assertThat(e.getMessage()).contains(MESSAGE_PART)
                .contains("COMPUTE WS-TEMP = A / B")
                .contains("compare that field instead");
    }

    // ------------------------------------------------------------------ rejected divisors

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "IF NUM / CNT > 1 CONTINUE END-IF.|CNT",                       // variable divisor
            "IF NUM > 100 / CNT CONTINUE END-IF.|CNT",                     // right-hand side
            "IF (NUM + 1) / (CNT + 1) > 1 CONTINUE END-IF.|CNT",           // expression divisor
            "IF NUM / (CNT * 2) > 1 CONTINUE END-IF.|CNT",
            "IF NUM / 0 > 1 CONTINUE END-IF.|0 >",                         // literal zero
            "IF NUM / 0.00 > 1 CONTINUE END-IF.|0.00",
            "IF NUM / ZERO > 1 CONTINUE END-IF.|ZERO",
            "IF NUM / - 2 > 1 CONTINUE END-IF.|2 >",                       // unary minus is not a single literal
            "IF NUM / (1 + 1) > 1 CONTINUE END-IF.|1 + 1",                 // never folded
            "IF NUM / 2 / CNT > 1 CONTINUE END-IF.|CNT",                   // inner division is fine, outer is not
            "IF NUM / CNT / 2 > 1 CONTINUE END-IF.|CNT",                   // outer is fine, inner is not
            "IF NUM = 1 AND 5 / CNT < 2 CONTINUE END-IF.|CNT",
            "IF NUM = 1 OR 5 / CNT < 2 CONTINUE END-IF.|CNT",
            "IF NOT NUM / CNT > 1 CONTINUE END-IF.|CNT",
            "IF NUM / CNT IS POSITIVE CONTINUE END-IF.|CNT",
            "IF NUM / CNT IS NOT ZERO CONTINUE END-IF.|CNT",
            "IF - (NUM / CNT) < 0 CONTINUE END-IF.|CNT",
    })
    void divisionByAnythingButANonZeroLiteralIsRejectedInAnIf(String statement, String at) {
        rejected(statement, at);
    }

    // ------------------------------------------------------------------ every condition context

    @ParameterizedTest
    @ValueSource(strings = {"PERFORM P1 UNTIL NUM / CNT > 1.", "PERFORM P1 UNTIL NUM > 5 OR 1 / CNT = 0."})
    void rejectedInPerformUntil(String statement) {
        rejected(statement, "CNT", "P1.", "  CONTINUE.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PERFORM UNTIL NUM / CNT > 1", "PERFORM UNTIL NOT 1 / CNT = 0"})
    void rejectedInInlinePerformUntil(String statement) {
        rejected(statement, "CNT", "  CONTINUE", "END-PERFORM.");
    }

    @Test
    void rejectedInPerformVaryingUntil() {
        rejected("PERFORM P1 VARYING CNT FROM 1 BY 1 UNTIL CNT > 100 / NUM.", "NUM", "P1.", "  CONTINUE.");
        rejected("PERFORM VARYING CNT FROM 1 BY 1 UNTIL 5 / NUM > CNT", "NUM", "  CONTINUE", "END-PERFORM.");
    }

    @Test
    void rejectedInANestedIfAfterOtherStatements() {
        UnsupportedFeatureException e = error(source(
                "MOVE 1 TO NUM",
                "IF NUM > 0",
                "   IF 7 / CNT > 1 CONTINUE END-IF",
                "END-IF."), UnsupportedFeatureException.class, P + 2, 8 + "   IF 7 / ".length());
        assertThat(e.getMessage()).contains(MESSAGE_PART);
    }

    @Test
    void rejectedInAnIfInsideAParagraph() {
        error(source("P1.", "  IF NUM / CNT > 1 CONTINUE END-IF."), UnsupportedFeatureException.class, P + 1,
                8 + "  IF NUM / ".length());
    }

    // ------------------------------------------------------------------ allowed

    @ParameterizedTest
    @ValueSource(strings = {
            "IF NUM / 2 > 1 CONTINUE END-IF.",
            "IF NUM / 2.5 > 1 CONTINUE END-IF.",
            "IF NUM / -2 > 1 CONTINUE END-IF.",                     // a signed literal is one literal
            "IF NUM / 2 / 4 > 1 CONTINUE END-IF.",
            "IF (NUM + CNT) / 3 > 1 CONTINUE END-IF.",
            "IF NUM / 0.5 IS POSITIVE CONTINUE END-IF.",
            "IF NUM > 100 / 4 AND CNT / 10 < 3 CONTINUE END-IF.",
            "PERFORM P1 UNTIL NUM / 2 > 5.",
    })
    void divisionByANonZeroLiteralIsAllowed(String statement) {
        validate(source(statement, "P1.", "  CONTINUE."));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "COMPUTE DEC = NUM / CNT.",
            "DIVIDE CNT INTO NUM.",
            "DIVIDE NUM BY CNT GIVING DEC.",
            "IF NUM > 1 COMPUTE DEC = NUM / CNT END-IF.",           // in the body of an IF, not in its condition
            "PERFORM 3 TIMES COMPUTE DEC = NUM / CNT END-PERFORM.",
    })
    void divisionOutsideConditionsIsStillAllowed(String statement) {
        validate(source(statement));
    }

    @Test
    void theWorkaroundTheMessageSuggestsIsAccepted() {
        validate(source("COMPUTE DEC = NUM / CNT", "IF DEC > 1 CONTINUE END-IF."));
    }
}
