package dev.seance.core.parser;

import static dev.seance.core.parser.ParserTestSupport.PROC_FIRST_LINE;
import static dev.seance.core.parser.ParserTestSupport.proc;
import static dev.seance.core.parser.ParserTestSupport.src;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.seance.core.ParseException;
import dev.seance.core.SeanceException;
import dev.seance.core.UnsupportedFeatureException;
import dev.seance.core.ast.Program;
import dev.seance.core.semantic.Validator;

/** Req 19: error reporting of the whole front end. */
class FrontEndTest {

    private static SeanceException frontEndError(String source) {
        Throwable t = catchThrowable(() -> {
            Program p = new FrontEnd().parse(source);
            new Validator().validate(p);
        });
        assertThat(t).isInstanceOf(SeanceException.class);
        SeanceException e = (SeanceException) t;
        assertThat(e.line()).isGreaterThanOrEqualTo(1);
        assertThat(e.column()).isGreaterThanOrEqualTo(1);
        assertThat(e.getMessage()).isNotBlank();
        return e;
    }

    @Test
    void firstErrorInSourceOrderIsReported() {
        SeanceException e = frontEndError(proc(
                "DISPLAY 'OK'.",
                "  FROBNICATE X.",
                "EVALUATE TRUE.",
                "DISPLAY 'unterminated"));
        // The unknown verb on line 2 comes before the unsupported verb on line 3 and the lexer error
        // (unterminated literal) on line 4, so it is the one reported.
        assertThat(e).isExactlyInstanceOf(ParseException.class);
        assertThat(e.getMessage()).contains("FROBNICATE");
        assertThat(e.line()).isEqualTo(PROC_FIRST_LINE + 1);
        assertThat(e.column()).isEqualTo(10);
    }

    @Test
    void lexerErrorBeforeParserErrorIsReported() {
        SeanceException e = frontEndError(proc("DISPLAY 'oops", "FROBNICATE X."));
        assertThat(e).isExactlyInstanceOf(ParseException.class);
        assertThat(e.getMessage()).contains("Unterminated");
        assertThat(e.line()).isEqualTo(PROC_FIRST_LINE);
    }

    @Test
    void normalizerErrorAfterAParserErrorIsNotReported() {
        String source = proc("FROBNICATE X.") + "      X bad indicator\n" + "      -continuation\n";
        SeanceException e = frontEndError(source);
        assertThat(e.getMessage()).contains("FROBNICATE");

        SeanceException onlyNormalizer = frontEndError(proc("DISPLAY 'A'.") + "      -continuation\n");
        assertThat(onlyNormalizer).isExactlyInstanceOf(UnsupportedFeatureException.class);
        assertThat(onlyNormalizer.line()).isEqualTo(PROC_FIRST_LINE + 1);
        assertThat(onlyNormalizer.column()).isEqualTo(7);
    }

    @Test
    void unsupportedBeforeMalformedIsReportedFirst() {
        SeanceException e = frontEndError(proc("EVALUATE TRUE.", "FROBNICATE X."));
        assertThat(e).isExactlyInstanceOf(UnsupportedFeatureException.class);
        assertThat(e.line()).isEqualTo(PROC_FIRST_LINE);
    }

    @Test
    void validatorReportsTheFirstSemanticError() {
        String source = src(
                "IDENTIFICATION DIVISION.",
                "PROGRAM-ID. T.",
                "DATA DIVISION.",
                "WORKING-STORAGE SECTION.",
                "01 N PIC 9.",
                "PROCEDURE DIVISION.",
                "MOVE 1 TO FIRST-UNKNOWN.",
                "MOVE 1 TO SECOND-UNKNOWN.");
        SeanceException e = frontEndError(source);
        assertThat(e.getMessage()).contains("FIRST-UNKNOWN");
        assertThat(e.line()).isEqualTo(7);
    }

    @Test
    void truncatedSourceNamesTheExpectedElementJustAfterTheLastToken() {
        SeanceException e = frontEndError(src("IDENTIFICATION DIVISION.", "PROGRAM-ID. T.", "PROCEDURE DIVISION.",
                "  MOVE 1 TO"));
        assertThat(e).isExactlyInstanceOf(ParseException.class);
        assertThat(e.getMessage()).contains("identifier").contains("end of the source");
        assertThat(e.line()).isEqualTo(4);
        assertThat(e.column()).isEqualTo(19);

        SeanceException noPeriod = frontEndError(src("IDENTIFICATION DIVISION.", "PROGRAM-ID. T"));
        assertThat(noPeriod.getMessage()).contains("'.'");
        assertThat(noPeriod.line()).isEqualTo(2);
        assertThat(noPeriod.column()).isEqualTo(21);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "\n\n\n", "      * just a comment\n", "   \r\n  \r\n"})
    void emptySourceReportsLineOneColumnOne(String source) {
        SeanceException e = frontEndError(source);
        assertThat(e).isExactlyInstanceOf(ParseException.class);
        assertThat(e.line()).isEqualTo(1);
        assertThat(e.column()).isEqualTo(1);
        assertThat(e.getMessage()).contains("IDENTIFICATION DIVISION");
    }

    @Test
    void unexpectedTokenMessagesNameTheTokenAndTheExpectedElement() {
        SeanceException e = frontEndError(proc("ADD 1 FROM X."));
        assertThat(e.getMessage()).contains("'FROM'").contains("TO or GIVING");

        SeanceException lit = frontEndError(proc("MOVE 'A' 'B'."));
        assertThat(lit.getMessage()).contains("'B'").contains("TO");
    }
}
