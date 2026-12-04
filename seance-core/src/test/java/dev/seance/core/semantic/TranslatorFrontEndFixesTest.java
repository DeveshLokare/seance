package dev.seance.core.semantic;

import static dev.seance.core.semantic.SemanticTestSupport.DATA_FIRST_LINE;
import static dev.seance.core.semantic.SemanticTestSupport.P;
import static dev.seance.core.semantic.SemanticTestSupport.error;
import static dev.seance.core.semantic.SemanticTestSupport.parse;
import static dev.seance.core.semantic.SemanticTestSupport.source;
import static dev.seance.core.semantic.SemanticTestSupport.validate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.seance.core.ParseException;
import dev.seance.core.SeanceException;
import dev.seance.core.UnsupportedFeatureException;
import dev.seance.core.ast.AstEquality;
import dev.seance.core.ast.Display;
import dev.seance.core.ast.NumberLiteral;
import dev.seance.core.ast.Program;
import dev.seance.core.print.CobolPrinter;

/** Front-end fixes the translator needs (java-translator spec, requirement 19). */
class TranslatorFrontEndFixesTest {

    private static final int D = DATA_FIRST_LINE;

    // ------------------------------------------------------------------ literal spelling (19.1)

    @Test
    void numericLiteralsKeepTheirSpelling() {
        Program p = parse(source("DISPLAY 007 +4.0 12.50 -3 5."));
        Display d = (Display) p.leadingStatements().get(0);
        List<String> spelled = d.operands().stream().map(o -> ((NumberLiteral) o).text()).toList();
        assertThat(spelled).containsExactly("007", "+4.0", "12.50", "-3", "5");
        assertThat(((NumberLiteral) d.operands().get(0)).value()).isEqualByComparingTo(new BigDecimal("7"));
    }

    @Test
    void syntheticLiteralsSpellTheirPlainValue() {
        assertThat(new NumberLiteral(new BigDecimal("1E+2")).text()).isEqualTo("100");
        assertThat(new NumberLiteral(new BigDecimal("-0.50")).text()).isEqualTo("-0.50");
    }

    @Test
    void printerKeepsTheSpellingAndTheRoundTripIsStable() {
        Program p = parse(source("DISPLAY 007 +4.0 12.50.", "MOVE 007 TO TXT."));
        String printed = new CobolPrinter().print(p);
        assertThat(printed).contains("007", "+4.0", "12.50");
        Program again = parse(printed);
        assertThat(AstEquality.equal(p, again)).isTrue();
        assertThat(new CobolPrinter().print(again)).isEqualTo(printed);
    }

    // ------------------------------------------------------------------ MOVE of signed literals (19.2)

    @ParameterizedTest
    @ValueSource(strings = {"MOVE +5 TO TXT.", "MOVE -5 TO TXT.", "MOVE -0 TO TXT.", "MOVE +0 TO ALPHA."})
    void signedLiteralMovedToAlphanumericIsRejected(String statement) {
        UnsupportedFeatureException e = error(source(statement), UnsupportedFeatureException.class, P, 8 + 0);
        assertThat(e.getMessage()).contains("Numeric-to-alphanumeric MOVE");
    }

    @ParameterizedTest
    @ValueSource(strings = {"MOVE 5 TO TXT.", "MOVE 007 TO TXT.", "MOVE 0 TO ALPHA."})
    void unsignedIntegerLiteralMovedToAlphanumericIsAccepted(String statement) {
        validate(source(statement));
    }

    // ------------------------------------------------------------------ TIMES count (probes N12b, N12c)

    @Test
    void timesCountWithDecimalDigitsIsRejected() {
        String line = "PERFORM P1 DEC TIMES.";
        ParseException e = error(source(line, "P1.", "  STOP RUN."), ParseException.class, P, 8 + line.indexOf("DEC"));
        assertThat(e.getMessage()).contains("integer count", "DEC");
        // A decimal literal count never reaches the Validator: the parser rejects it already.
        String literal = source("PERFORM P1 2.7 TIMES.", "P1.", "  STOP RUN.");
        assertThat(catchThrowable(() -> parse(literal))).isInstanceOf(ParseException.class)
                .hasMessageContaining("unsigned integer");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PERFORM P1 NUM TIMES.", "PERFORM P1 SNUM TIMES.", "PERFORM P1 3 TIMES.",
            "PERFORM P1 0 TIMES.", "PERFORM P1 CNT TIMES."})
    void integerTimesCountIsAccepted(String statement) {
        validate(source(statement, "P1.", "  STOP RUN."));
    }

    @Test
    void inlineTimesCountIsChecked() {
        error(source("PERFORM DEC TIMES", "  CONTINUE", "END-PERFORM."), ParseException.class, P, 8 + "PERFORM ".length());
    }

    // ------------------------------------------------------------------ VALUE clauses (probes N14 to N17)

    @ParameterizedTest
    @ValueSource(strings = {"01 U PIC 9 VALUE -1.", "01 U PIC 9(3)V99 VALUE -0.5.", "01 U PIC 99 VALUE -10."})
    void negativeValueForUnsignedItemIsRejected(String item) {
        Throwable t = catchThrowable(() -> validateAll(source(List.of(item), "STOP RUN.")));
        assertThat(t).isExactlyInstanceOf(ParseException.class);
        SeanceException e = (SeanceException) t;
        assertThat(e.line()).isEqualTo(D);
        assertThat(e.getMessage()).contains("U", "not signed");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "01 A PIC S9 VALUE -1.",          // signed: fine
            "01 A PIC 99 VALUE 99.",          // exact limit
            "01 A PIC X(3) VALUE 'ABC'.",     // exact limit
            "01 A PIC 9V9 VALUE 1.2.",        // exact limit
            "01 A PIC 99 VALUE 123.",         // N15: accepted by cobc with a warning
            "01 A PIC X(3) VALUE 'ABCDE'.",   // N14
            "01 A PIC 9V9 VALUE 1.25.",       // N16
    })
    void otherValueClausesAreAccepted(String item) {
        validate(source(List.of(item), "STOP RUN."));
    }

    private static void validateAll(String source) {
        validate(source);
    }
}
