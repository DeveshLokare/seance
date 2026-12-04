package dev.seance.core.semantic;

import static dev.seance.core.semantic.SemanticTestSupport.DATA_FIRST_LINE;
import static dev.seance.core.semantic.SemanticTestSupport.P;
import static dev.seance.core.semantic.SemanticTestSupport.error;
import static dev.seance.core.semantic.SemanticTestSupport.source;
import static dev.seance.core.semantic.SemanticTestSupport.validate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.util.List;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import dev.seance.core.ParseException;
import dev.seance.core.UnsupportedFeatureException;
import dev.seance.core.ast.Program;

class ValidatorTest {

    private static final int D = DATA_FIRST_LINE;

    /** Column of the first occurrence of {@code token} in a procedure line. */
    private static int col(String line, String token) {
        int i = line.indexOf(token);
        assertThat(i).as("token %s in %s", token, line).isNotNegative();
        return 8 + i;
    }

    // ====================================================================== references (11.4)

    @Nested
    class References {

        @Test
        void validProgramIsReturnedUnchanged() {
            Program p = validate(source(
                    "MOVE 5 TO NUM CNT.",
                    "PERFORM P1.",
                    "STOP RUN.",
                    "P1.",
                    "  COMPUTE DEC ROUNDED = NUM * 1.5 + SNUM ** 2",
                    "  IF NUM > CNT AND TXT = 'ABC' DISPLAY TXT NUM END-IF",
                    "  PERFORM P2 3 TIMES.",
                    "P2.",
                    "  ACCEPT TXT."));
            assertThat(p.paragraphs()).hasSize(2);
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "MOVE NOPE TO NUM.",
                "MOVE NUM TO NUM NOPE.",
                "ADD NOPE TO NUM.",
                "ADD 1 TO NOPE.",
                "ADD 1 NUM GIVING NOPE.",
                "SUBTRACT NOPE FROM NUM.",
                "SUBTRACT 1 FROM NOPE GIVING NUM.",
                "MULTIPLY NOPE BY NUM.",
                "MULTIPLY 2 BY NUM GIVING NOPE.",
                "DIVIDE NOPE INTO NUM.",
                "DIVIDE NUM BY NOPE GIVING CNT.",
                "COMPUTE NOPE = 1.",
                "COMPUTE NUM = 1 + NOPE.",
                "IF NOPE = 1 CONTINUE END-IF.",
                "IF NUM = 1 AND 2 < NOPE CONTINUE END-IF.",
                "IF NOPE IS POSITIVE CONTINUE END-IF.",
                "DISPLAY 'X' NOPE.",
                "ACCEPT NOPE.",
                "PERFORM NOPE TIMES END-PERFORM.",
                "PERFORM VARYING NOPE FROM 1 BY 1 UNTIL NUM > 3 END-PERFORM.",
                "PERFORM UNTIL NOPE > 3 END-PERFORM.",
        })
        void unknownIdentifierInEveryStatementKind(String statement) {
            ParseException e = error(source(statement), ParseException.class, P, col(statement, "NOPE"));
            assertThat(e.getMessage()).contains("Unknown identifier NOPE");
        }

        @Test
        void unknownIdentifierInsideNestedStatements() {
            error(source("IF NUM = 1", "  PERFORM 2 TIMES", "    DISPLAY NOPE", "  END-PERFORM", "END-IF."),
                    ParseException.class, P + 2, 20);
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
                "MOVE GRP TO NUM.                 | MOVE",
                "MOVE 1 TO GRP.                   | MOVE",
                "ADD GRP TO NUM.                  | arithmetic",
                "ADD 1 TO GRP.                    | arithmetic",
                "COMPUTE NUM = GRP + 1.           | arithmetic",
                "COMPUTE GRP = 1.                 | COMPUTE",
                "DISPLAY GRP.                     | DISPLAY",
                "ACCEPT GRP.                      | ACCEPT",
                "PERFORM GRP TIMES END-PERFORM. | arithmetic",
                "PERFORM VARYING GRP FROM 1 BY 1 UNTIL NUM > 1 END-PERFORM. | PERFORM VARYING",
                "IF GRP = SPACES CONTINUE END-IF. | condition",
                "IF GRP IS ZERO CONTINUE END-IF.  | condition",
        })
        void groupItemMisusePerContext(String statement, String context) {
            UnsupportedFeatureException e = error(source(statement), UnsupportedFeatureException.class, P,
                    col(statement, "GRP"));
            assertThat(e.getMessage()).contains("Group item GRP").contains(context);
        }

        @Test
        void unknownParagraph() {
            ParseException e = error(source("PERFORM MISSING-PARA.", "P1.", "STOP RUN."),
                    ParseException.class, P, 16);
            assertThat(e.getMessage()).contains("MISSING-PARA");
            error(source("PERFORM NUM.", "P1.", "STOP RUN."), ParseException.class, P, 16);
        }

        @Test
        void selfRecursion() {
            UnsupportedFeatureException e = error(source("P1.", "  DISPLAY 'X'", "  PERFORM P1."),
                    UnsupportedFeatureException.class, P + 2, 10);
            assertThat(e.getMessage()).contains("Recursive PERFORM").contains("P1 -> P1");
        }

        @Test
        void threeParagraphCycle() {
            UnsupportedFeatureException e = error(source(
                    "PERFORM A-PARA.",
                    "STOP RUN.",
                    "A-PARA.",
                    "  PERFORM B-PARA.",
                    "B-PARA.",
                    "  IF NUM = 1 PERFORM C-PARA END-IF.",
                    "C-PARA.",
                    "  PERFORM 2 TIMES",
                    "    PERFORM A-PARA",
                    "  END-PERFORM."), UnsupportedFeatureException.class, P + 8, 12);
            assertThat(e.getMessage()).contains("A-PARA -> B-PARA -> C-PARA -> A-PARA");
        }

        @Test
        void acyclicSharedTargetsAreFine() {
            validate(source("PERFORM A.", "PERFORM B.", "STOP RUN.", "A.", "PERFORM C.", "B.", "PERFORM C.",
                    "PERFORM A.", "C.", "CONTINUE."));
        }

        @Test
        void fallThroughIsNotRecursion() {
            validate(source("P1.", "  PERFORM P2.", "P2.", "  DISPLAY 'X'."));
        }
    }

    // ====================================================================== types (11.6)

    @Nested
    class Types {

        @Test
        void exponentMustBeANonNegativeIntegerLiteral() {
            UnsupportedFeatureException ident = error(source("COMPUTE NUM = 2 ** CNT."),
                    UnsupportedFeatureException.class, P, 27);
            assertThat(ident.getMessage()).contains("exponent");
            error(source("COMPUTE NUM = 2 ** 1.5."), UnsupportedFeatureException.class, P, 27);
            error(source("COMPUTE NUM = 2 ** -1."), UnsupportedFeatureException.class, P, 27);
            error(source("COMPUTE NUM = 2 ** - 1."), UnsupportedFeatureException.class, P, 29);
            error(source("COMPUTE NUM = 2 ** (1 + 1)."), UnsupportedFeatureException.class, P, 28);
            validate(source("COMPUTE NUM = 2 ** 0 + 3 ** 2 + 2 ** 2.0."));
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
                "ADD TXT TO NUM.                  | TXT",
                "ADD 1 TO TXT.                    | TXT",
                "SUBTRACT 1 FROM NUM GIVING TXT.  | TXT",
                "MULTIPLY TXT BY NUM.             | TXT",
                "DIVIDE 2 INTO TXT.               | TXT",
                "DIVIDE NUM BY TXT GIVING NUM.    | TXT",
                "COMPUTE TXT = 1.                 | TXT",
                "COMPUTE NUM = TXT + 1.           | TXT",
                "COMPUTE NUM = 'A' + 1.           | 'A'",
                "COMPUTE NUM = SPACES.            | SPACES",
                "PERFORM TXT TIMES END-PERFORM. | TXT",
                "PERFORM VARYING TXT FROM 1 BY 1 UNTIL NUM > 1 END-PERFORM. | TXT",
                "PERFORM VARYING NUM FROM TXT BY 1 UNTIL NUM > 1 END-PERFORM. | TXT",
                "PERFORM VARYING NUM FROM 1 BY TXT UNTIL NUM > 1 END-PERFORM. | TXT",
                "IF NUM + TXT > 1 CONTINUE END-IF. | TXT",
        })
        void alphanumericOperandsInArithmeticAreParseErrors(String statement, String offending) {
            error(source(statement), ParseException.class, P, col(statement, offending));
        }

        @ParameterizedTest
        @ValueSource(strings = {"MOVE TXT TO NUM.", "MOVE 'ABC' TO NUM.", "MOVE SPACES TO NUM.", "MOVE SPACE TO CNT NUM."})
        void alphanumericToNumericMoveIsUnsupported(String statement) {
            UnsupportedFeatureException e = error(source(statement), UnsupportedFeatureException.class, P, 8);
            assertThat(e.getMessage()).contains("Alphanumeric-to-numeric MOVE");
        }

        @ParameterizedTest
        @ValueSource(strings = {"MOVE SNUM TO TXT.", "MOVE DEC TO TXT.", "MOVE -5 TO TXT.", "MOVE 1.5 TO TXT.",
                "MOVE 2.0 TO TXT."})
        void signedOrDecimalNumericToAlphanumericMoveIsUnsupported(String statement) {
            UnsupportedFeatureException e = error(source(statement), UnsupportedFeatureException.class, P, 8);
            assertThat(e.getMessage()).contains("Numeric-to-alphanumeric MOVE");
        }

        @Test
        void allowedMoves() {
            validate(source(
                    "MOVE NUM TO TXT.",
                    "MOVE 42 TO TXT ALPHA.",
                    "MOVE ZEROS TO TXT.",
                    "MOVE ZERO TO NUM.",
                    "MOVE 'AB' TO TXT.",
                    "MOVE ALPHA TO TXT.",
                    "MOVE SPACES TO TXT.",
                    "MOVE DEC TO NUM SNUM.",
                    "MOVE -1.5 TO SNUM."));
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
                "IF TXT = 1 CONTINUE END-IF.            | TXT",
                "IF NUM = 'A' CONTINUE END-IF.          | NUM",
                "IF 1 < ALPHA CONTINUE END-IF.          | 1",
                "IF NUM = SPACES CONTINUE END-IF.       | NUM",
                "IF NUM + 1 > TXT CONTINUE END-IF.      | NUM",
                "IF TXT IS POSITIVE CONTINUE END-IF.    | TXT",
                "IF 'A' IS ZERO CONTINUE END-IF.        | 'A'",
                "IF SPACES IS NEGATIVE CONTINUE END-IF. | SPACES",
                "IF NUM = 1 OR TXT > 2 CONTINUE END-IF. | TXT",
        })
        void mixedComparisonsAndAlphanumericSignTestsAreUnsupported(String statement, String at) {
            error(source(statement), UnsupportedFeatureException.class, P, col(statement, at));
        }

        @Test
        void allowedComparisons() {
            validate(source(
                    "IF TXT = ALPHA OR TXT = 'ABC' OR TXT = SPACES OR TXT = ZERO",
                    "   CONTINUE END-IF.",
                    "IF NUM = ZERO AND NUM + 1 > DEC * 2 AND NUM IS NOT NEGATIVE",
                    "   CONTINUE END-IF.",
                    "IF ZERO = NUM CONTINUE END-IF."));
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "01 N PIC 9 VALUE 'A'.",
                "01 N PIC 9 VALUE SPACES.",
                "01 N PIC 9 VALUE SPACE.",
                "01 X PIC X VALUE 1.",
                "01 X PIC X(3) VALUE -1.5.",
        })
        void valueMustMatchThePic(String entry) {
            ParseException e = error(source(List.of(entry), "STOP RUN."), ParseException.class, D, col(entry, "VALUE"));
            assertThat(e.getMessage()).contains("VALUE");
        }

        @Test
        void allowedValues() {
            validate(source(List.of(
                    "01 A PIC 9 VALUE 1.", "01 B PIC 9 VALUE ZERO.", "01 C PIC X VALUE 'Q'.", "01 D PIC X VALUE SPACES.",
                    "01 E PIC X VALUE ZEROES.", "01 G.", "   05 H PIC 9 VALUE 2."), "STOP RUN."));
        }

        @Test
        void nestedValueMismatchIsFound() {
            error(source(List.of("01 G.", "   05 H PIC 9 VALUE 'X'."), "STOP RUN."), ParseException.class, D + 1, 22);
        }
    }

    // ====================================================================== exception boundary (11.7)

    @Test
    void seanceExceptionsPassThroughUnchanged() {
        Program p = SemanticTestSupport.parse(source("DISPLAY NOPE."));
        Throwable t = catchThrowable(() -> new Validator().validate(p));
        assertThat(t).isExactlyInstanceOf(ParseException.class).hasNoCause();
    }

    @Test
    void internalErrorsBecomeParseExceptionsWithTheCause() {
        IllegalStateException bug = new IllegalStateException("bug");
        ParseException e = Validator.internalError(bug, 0, -3);
        assertThat(e.line()).isEqualTo(1);
        assertThat(e.column()).isEqualTo(1);
        assertThat(e).hasCause(bug);
        assertThat(e.getMessage()).contains("Internal error");
    }

    @Test
    void validateUnguardedRunsTheSameChecks() {
        Program p = SemanticTestSupport.parse(source("STOP RUN."));
        assertThat(new Validator().validateUnguarded(p)).isSameAs(p);
    }
}
