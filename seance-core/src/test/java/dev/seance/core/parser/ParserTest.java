package dev.seance.core.parser;

import static dev.seance.core.parser.ParserTestSupport.DATA_FIRST_LINE;
import static dev.seance.core.parser.ParserTestSupport.PROC_FIRST_LINE;
import static dev.seance.core.parser.ParserTestSupport.data;
import static dev.seance.core.parser.ParserTestSupport.error;
import static dev.seance.core.parser.ParserTestSupport.id;
import static dev.seance.core.parser.ParserTestSupport.num;
import static dev.seance.core.parser.ParserTestSupport.parse;
import static dev.seance.core.parser.ParserTestSupport.proc;
import static dev.seance.core.parser.ParserTestSupport.single;
import static dev.seance.core.parser.ParserTestSupport.src;
import static dev.seance.core.parser.ParserTestSupport.statements;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import dev.seance.core.ParseException;
import dev.seance.core.UnsupportedFeatureException;
import dev.seance.core.ast.Accept;
import dev.seance.core.ast.AddGiving;
import dev.seance.core.ast.AddTo;
import dev.seance.core.ast.AlphanumericPic;
import dev.seance.core.ast.And;
import dev.seance.core.ast.AstEquality;
import dev.seance.core.ast.BinOp;
import dev.seance.core.ast.BinaryOp;
import dev.seance.core.ast.Compute;
import dev.seance.core.ast.Condition;
import dev.seance.core.ast.Continue;
import dev.seance.core.ast.DataItem;
import dev.seance.core.ast.Display;
import dev.seance.core.ast.DivideByGiving;
import dev.seance.core.ast.DivideInto;
import dev.seance.core.ast.DivideIntoGiving;
import dev.seance.core.ast.Expression;
import dev.seance.core.ast.Figurative;
import dev.seance.core.ast.FigurativeOperand;
import dev.seance.core.ast.FigurativeValue;
import dev.seance.core.ast.Goback;
import dev.seance.core.ast.Identifier;
import dev.seance.core.ast.If;
import dev.seance.core.ast.Move;
import dev.seance.core.ast.MultiplyBy;
import dev.seance.core.ast.MultiplyGiving;
import dev.seance.core.ast.Not;
import dev.seance.core.ast.NumericPic;
import dev.seance.core.ast.NumericValue;
import dev.seance.core.ast.Or;
import dev.seance.core.ast.Paragraph;
import dev.seance.core.ast.Perform;
import dev.seance.core.ast.PerformOnce;
import dev.seance.core.ast.PerformTimes;
import dev.seance.core.ast.PerformUntil;
import dev.seance.core.ast.PerformVarying;
import dev.seance.core.ast.Program;
import dev.seance.core.ast.RelOp;
import dev.seance.core.ast.Relational;
import dev.seance.core.ast.RoundTarget;
import dev.seance.core.ast.Sign;
import dev.seance.core.ast.SignCondition;
import dev.seance.core.ast.Statement;
import dev.seance.core.ast.StopRun;
import dev.seance.core.ast.StringLiteral;
import dev.seance.core.ast.StringValue;
import dev.seance.core.ast.SubtractFrom;
import dev.seance.core.ast.SubtractGiving;
import dev.seance.core.ast.UnaryMinus;

class ParserTest {

    private static final int P = PROC_FIRST_LINE;
    private static final int D = DATA_FIRST_LINE;

    private static void assertExpr(Expression actual, Expression expected) {
        assertThat(AstEquality.equal(actual, expected)).as("expression %s", actual).isTrue();
    }

    private static void assertCond(Condition actual, Condition expected) {
        assertThat(AstEquality.equal(actual, expected)).as("condition %s", actual).isTrue();
    }

    private static Expression computeExpr(String expression) {
        return ((Compute) single("COMPUTE X = " + expression + ".")).expr();
    }

    private static Condition ifCondition(String condition) {
        return ((If) single("IF " + condition + " CONTINUE END-IF.")).condition();
    }

    private static BinaryOp bin(BinOp op, Expression l, Expression r) {
        return new BinaryOp(op, l, r);
    }

    private static Relational rel(Expression l, RelOp op, Expression r) {
        return new Relational(l, op, r);
    }

    // ====================================================================== headers (7.2)

    @Nested
    class Headers {

        @Test
        void extractsProgramId() {
            Program p = parse(src("IDENTIFICATION DIVISION.", "PROGRAM-ID. Simple-Interest.", "PROCEDURE DIVISION."));
            assertThat(p.programId()).isEqualTo("SIMPLE-INTEREST");
            assertThat(p.workingStorage()).isEmpty();
            assertThat(p.leadingStatements()).isEmpty();
            assertThat(p.paragraphs()).isEmpty();
        }

        @Test
        void periodAfterProgramIdIsOptional() {
            assertThat(parse(src("IDENTIFICATION DIVISION.", "PROGRAM-ID DEMO.", "PROCEDURE DIVISION.")).programId())
                    .isEqualTo("DEMO");
        }

        @Test
        void skipsIgnorableParagraphs() {
            Program p = parse(src(
                    "IDENTIFICATION DIVISION.",
                    "PROGRAM-ID. DEMO.",
                    "AUTHOR. Grace Hopper.",
                    "INSTALLATION. Mainframe 7 room B.",
                    "DATE-WRITTEN. 1959-05-28.",
                    "DATE-COMPILED. TODAY.",
                    "SECURITY. NONE WHATSOEVER.",
                    "REMARKS. 'Prints a greeting' 42 + - * ( ).",
                    "PROCEDURE DIVISION.",
                    "DISPLAY 'HI'."));
            assertThat(p.programId()).isEqualTo("DEMO");
            assertThat(p.leadingStatements()).hasSize(1);
        }

        @Test
        void missingIdentificationDivision() {
            error(src("PROGRAM-ID. DEMO.", "PROCEDURE DIVISION."), ParseException.class, 1, 8);
            ParseException e = error(src("   IDENTIFICATION PROGRAM-ID."), ParseException.class, 1, 26);
            assertThat(e.getMessage()).contains("DIVISION").contains("'PROGRAM-ID'");
        }

        @Test
        void missingProgramId() {
            ParseException e = error(src("IDENTIFICATION DIVISION.", "AUTHOR. ME.", "PROCEDURE DIVISION."),
                    ParseException.class, 2, 8);
            assertThat(e.getMessage()).contains("PROGRAM-ID").contains("'AUTHOR'");
        }

        @Test
        void configurationSectionIsSkipped() {
            Program p = parse(src(
                    "IDENTIFICATION DIVISION.",
                    "PROGRAM-ID. DEMO.",
                    "ENVIRONMENT DIVISION.",
                    "CONFIGURATION SECTION.",
                    "SOURCE-COMPUTER. IBM-370.",
                    "OBJECT-COMPUTER. IBM-370.",
                    "PROCEDURE DIVISION.",
                    "STOP RUN."));
            assertThat(p.leadingStatements()).singleElement().isInstanceOf(StopRun.class);
        }

        @Test
        void emptyEnvironmentDivisionIsAccepted() {
            Program p = parse(src("IDENTIFICATION DIVISION.", "PROGRAM-ID. DEMO.", "ENVIRONMENT DIVISION.",
                    "PROCEDURE DIVISION.", "GOBACK."));
            assertThat(p.leadingStatements()).singleElement().isInstanceOf(Goback.class);
        }

        @Test
        void inputOutputSectionIsUnsupported() {
            UnsupportedFeatureException e = error(src(
                    "IDENTIFICATION DIVISION.",
                    "PROGRAM-ID. DEMO.",
                    "ENVIRONMENT DIVISION.",
                    "CONFIGURATION SECTION.",
                    "SOURCE-COMPUTER. X.",
                    "  INPUT-OUTPUT SECTION.",
                    "PROCEDURE DIVISION."), UnsupportedFeatureException.class, 6, 10);
            assertThat(e.getMessage()).contains("INPUT-OUTPUT SECTION");
            error(src("IDENTIFICATION DIVISION.", "PROGRAM-ID. DEMO.", "ENVIRONMENT DIVISION.",
                    "INPUT-OUTPUT SECTION."), UnsupportedFeatureException.class, 4, 8);
        }

        @Test
        void usingAndReturningAreUnsupported() {
            UnsupportedFeatureException using = error(src("IDENTIFICATION DIVISION.", "PROGRAM-ID. D.",
                    "PROCEDURE DIVISION USING A."), UnsupportedFeatureException.class, 3, 27);
            assertThat(using.getMessage()).contains("USING");
            UnsupportedFeatureException ret = error(src("IDENTIFICATION DIVISION.", "PROGRAM-ID. D.",
                    "PROCEDURE DIVISION RETURNING A."), UnsupportedFeatureException.class, 3, 27);
            assertThat(ret.getMessage()).contains("RETURNING");
        }

        @Test
        void copyIsUnsupportedInEveryDivision() {
            error(src("IDENTIFICATION DIVISION.", "PROGRAM-ID. D.", "AUTHOR. X.", "  COPY BOOK."),
                    UnsupportedFeatureException.class, 4, 10);
            error(src("IDENTIFICATION DIVISION.", "PROGRAM-ID. D.", "ENVIRONMENT DIVISION.",
                    "CONFIGURATION SECTION.", "COPY CFG."), UnsupportedFeatureException.class, 5, 8);
            UnsupportedFeatureException e = error(data("COPY FIELDS."), UnsupportedFeatureException.class, D, 8);
            assertThat(e.getMessage()).contains("COPY");
            error(proc("DISPLAY 'A'", "   COPY X."), UnsupportedFeatureException.class, P + 1, 11);
        }

        @Test
        void eofErrorsNameTheExpectedElementJustAfterTheLastToken() {
            ParseException e = error(src("IDENTIFICATION DIVISION.", "PROGRAM-ID. DEMO."),
                    ParseException.class, 2, 25);
            assertThat(e.getMessage()).contains("PROCEDURE DIVISION").contains("end of the source");

            ParseException noPeriod = error(proc("STOP RUN"), ParseException.class, P, 16);
            assertThat(noPeriod.getMessage()).contains("'.'");
        }

        @Test
        void emptySourceReportsLineOneColumnOne() {
            ParseException e = error("", ParseException.class, 1, 1);
            assertThat(e.getMessage()).contains("IDENTIFICATION");
            error("      * only a comment\n", ParseException.class, 1, 1);
        }

        @Test
        void tokensAfterTheProgramAreRejected() {
            error(proc("STOP RUN.", "END PROGRAM T."), ParseException.class, P + 1, 8);
        }
    }

    // ====================================================================== data division (7.4)

    @Nested
    class DataDivision {

        @Test
        void nestsGroupsAndLevel77Items() {
            Program p = parse(data(
                    "01 CUSTOMER.",
                    "   05 NAME PIC X(20).",
                    "   05 ADDR.",
                    "      10 CITY PIC X(10).",
                    "      10 ZIP PIC 9(5).",
                    "   05 BALANCE PIC S9(7)V99.",
                    "77 COUNTER PIC 99 VALUE 0.",
                    "1 FLAT PIC 9."));
            List<DataItem> ws = p.workingStorage();
            assertThat(ws).extracting(DataItem::name).containsExactly("CUSTOMER", "COUNTER", "FLAT");
            DataItem customer = ws.get(0);
            assertThat(customer.isGroup()).isTrue();
            assertThat(customer.level()).isEqualTo(1);
            assertThat(customer.children()).extracting(DataItem::name).containsExactly("NAME", "ADDR", "BALANCE");
            assertThat(customer.children().get(1).children()).extracting(DataItem::name).containsExactly("CITY", "ZIP");
            assertThat(customer.children().get(1).children().get(1).level()).isEqualTo(10);
            assertThat(customer.children().get(2).pic()).contains(new NumericPic(7, 2, true));
            assertThat(ws.get(1).level()).isEqualTo(77);
            assertThat(ws.get(1).line()).isEqualTo(D + 6);
            assertThat(ws.get(2).level()).isEqualTo(1);
        }

        @Test
        void siblingAfterDeeperLevelAttachesToTheRightParent() {
            DataItem g = parse(data("01 G.", "  05 A.", "    10 B PIC 9.", "  07 C PIC 9.", "  05 E PIC 9."))
                    .workingStorage().get(0);
            assertThat(g.children()).extracting(DataItem::name).containsExactly("A", "E");
            assertThat(g.children().get(0).children()).extracting(DataItem::name).containsExactly("B", "C");
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
                "PIC 9(3)V99         | 3 | 2 | false",
                "PICTURE S9(5)       | 5 | 0 | true",
                "PIC IS 99           | 2 | 0 | false",
                "PICTURE IS sv9      | 0 | 1 | true",
        })
        void numericPicForms(String clause, int i, int d, boolean signed) {
            DataItem item = parse(data("01 A " + clause + ".")).workingStorage().get(0);
            assertThat(item.pic()).contains(new NumericPic(i, d, signed));
        }

        @Test
        void alphanumericPic() {
            assertThat(parse(data("01 A PIC X(12).")).workingStorage().get(0).pic())
                    .contains(new AlphanumericPic(12));
        }

        @Test
        void valueForms() {
            List<DataItem> ws = parse(data(
                    "01 A PIC 9(3)V99 VALUE 12.50.",
                    "01 B PIC S9(3) VALUE IS -7.",
                    "01 C PIC X(5) VALUE 'It''s'.",
                    "01 D PIC X(5) VALUE \"dq\".",
                    "01 E PIC 9 VALUE ZERO.",
                    "01 F PIC 9 VALUE ZEROS.",
                    "01 G PIC 9 VALUE ZEROES.",
                    "01 H PIC X VALUE SPACE.",
                    "01 I PIC X VALUE SPACES.")).workingStorage();
            assertThat(ws.get(0).value()).contains(new NumericValue(new BigDecimal("12.50")));
            assertThat(ws.get(1).value()).contains(new NumericValue(new BigDecimal("-7")));
            assertThat(ws.get(2).value()).contains(new StringValue("It's"));
            assertThat(ws.get(3).value()).contains(new StringValue("dq"));
            for (int i = 4; i <= 6; i++) {
                assertThat(ws.get(i).value()).contains(new FigurativeValue(Figurative.ZERO));
            }
            assertThat(ws.get(7).value()).contains(new FigurativeValue(Figurative.SPACE));
            assertThat(ws.get(8).value()).contains(new FigurativeValue(Figurative.SPACE));
            assertThat(ws.get(0).valueLine()).isEqualTo(D);
            assertThat(ws.get(0).valueColumn()).isEqualTo(8 + 17);
        }

        @Test
        void clausesInAnyOrderAndUsageDisplay() {
            List<DataItem> ws = parse(data(
                    "01 A VALUE 5 PIC 9.",
                    "01 B PIC 9 USAGE DISPLAY.",
                    "01 C PIC 9 USAGE IS DISPLAY.",
                    "01 D PIC X DISPLAY.")).workingStorage();
            assertThat(ws.get(0).pic()).contains(new NumericPic(1, 0, false));
            assertThat(ws.get(0).value()).contains(new NumericValue(BigDecimal.valueOf(5)));
            assertThat(ws).hasSize(4);
        }

        @Test
        void otherDataSectionsAreUnsupported() {
            UnsupportedFeatureException e = error(src("IDENTIFICATION DIVISION.", "PROGRAM-ID. T.", "DATA DIVISION.",
                    "  FILE SECTION.", "PROCEDURE DIVISION."), UnsupportedFeatureException.class, 4, 10);
            assertThat(e.getMessage()).contains("FILE SECTION");
            error(src("IDENTIFICATION DIVISION.", "PROGRAM-ID. T.", "DATA DIVISION.", "WORKING-STORAGE SECTION.",
                    "01 A PIC 9.", "LINKAGE SECTION.", "PROCEDURE DIVISION."), UnsupportedFeatureException.class, 6, 8);
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
                "66 R RENAMES A.            | 8  | Level 66",
                "01 G. 88 OK VALUE 1.       | 14 | Level 88",
                "01 T PIC 9 OCCURS 5.       | 19 | OCCURS",
                "01 T REDEFINES U PIC 9.    | 13 | REDEFINES",
                "01 T PIC 9 COMP.           | 19 | COMP",
                "01 T PIC 9 COMP-3.         | 19 | COMP-3",
                "01 T PIC 9 BINARY.         | 19 | BINARY",
                "01 T PIC 9 USAGE COMP.     | 25 | COMP",
                "01 T PIC 9 PACKED-DECIMAL. | 19 | PACKED-DECIMAL",
                "01 FILLER PIC X.           | 11 | FILLER",
                "01 T PIC X VALUE ALL '*'.  | 25 | ALL",
                "01 T PIC 9 VALUE HIGH-VALUES. | 25 | HIGH-VALUES",
        })
        void unsupportedDataConstructs(String entry, int column, String named) {
            UnsupportedFeatureException e = error(data(entry), UnsupportedFeatureException.class, D, column);
            assertThat(e.getMessage()).contains(named);
        }

        @Test
        void unsupportedPicIsReportedAtThePicString() {
            UnsupportedFeatureException e = error(data("01 A PIC ZZ9.99."), UnsupportedFeatureException.class, D, 17);
            assertThat(e.getMessage()).contains("'Z'");
        }

        @Test
        void level77AsAGroupIsUnsupported() {
            error(data("77 A.", "   05 B PIC 9."), UnsupportedFeatureException.class, D + 1, 11);
        }

        @Test
        void valueOnAGroupIsUnsupportedAtValue() {
            UnsupportedFeatureException e = error(data("01 G VALUE 0.", "   05 B PIC 9."),
                    UnsupportedFeatureException.class, D, 13);
            assertThat(e.getMessage()).contains("VALUE on a group item");
        }

        @Test
        void missingPicIsAParseErrorAtTheLevelNumber() {
            error(data("77 A VALUE 1."), ParseException.class, D, 8);
            error(data("01 G.", "   05 B.", "01 C PIC 9."), ParseException.class, D + 1, 11);
            error(data("01 G.", "   05 B PIC 9.", "   05 C."), ParseException.class, D + 2, 11);
        }

        @Test
        void missingPeriodIsReportedAtTheNextToken() {
            ParseException e = error(data("01 A PIC 9", "01 B PIC 9."), ParseException.class, D + 1, 8);
            assertThat(e.getMessage()).contains("'.'").contains("'01'");
            error(data("01 A PIC 9 TOTAL."), ParseException.class, D, 19);
        }

        @Test
        void levelsOutsideTheSubset() {
            error(data("01 G.", "  03 A PIC 9."), UnsupportedFeatureException.class, D + 1, 10);
            error(data("50 A PIC 9."), ParseException.class, D, 8);
            error(data("05 A PIC 9."), ParseException.class, D, 8);
        }

        @Test
        void subordinateUnderAnElementaryItemIsRejected() {
            error(data("01 A PIC 9.", "  05 B PIC 9."), ParseException.class, D + 1, 10);
        }

        @Test
        void reservedWordAsDataNameIsRejected() {
            error(data("01 MOVE PIC 9."), ParseException.class, D, 11);
        }
    }

    // ====================================================================== structure and simple statements (8.2)

    @Nested
    class Structure {

        @Test
        void leadingStatementsAndParagraphs() {
            Program p = parse(proc(
                    "DISPLAY 'START'.",
                    "PERFORM MAIN-PARA.",
                    "MAIN-PARA.",
                    "    DISPLAY 'IN MAIN'",
                    "    DISPLAY 'STILL MAIN'.",
                    "    ACCEPT X.",
                    "EMPTY-PARA.",
                    "LAST-PARA.",
                    "    STOP RUN."));
            assertThat(p.leadingStatements()).hasSize(2);
            assertThat(p.paragraphs()).extracting(Paragraph::name).containsExactly("MAIN-PARA", "EMPTY-PARA", "LAST-PARA");
            assertThat(p.paragraphs().get(0).statements()).hasSize(3);
            assertThat(p.paragraphs().get(0).line()).isEqualTo(P + 2);
            assertThat(p.paragraphs().get(1).statements()).isEmpty();
            assertThat(p.paragraphs().get(2).statements()).singleElement().isInstanceOf(StopRun.class);
        }

        @Test
        void statementTextAndLineSpanLineBreaks() {
            Statement s = single("MOVE   'a  b'", "     TO", "  x  y.");
            assertThat(s.line()).isEqualTo(P);
            assertThat(s.column()).isEqualTo(8);
            assertThat(s.statementText()).isEqualTo("MOVE 'a  b' TO x y");
        }

        @Test
        void ifAndInlinePerformStatementTextIsTheHeaderOnly() {
            If s = (If) single("IF A > 1 THEN", "  DISPLAY A", "END-IF.");
            assertThat(s.statementText()).isEqualTo("IF A > 1 THEN");
            Perform p = (Perform) single("PERFORM VARYING I FROM 1 BY 1", "   UNTIL I > 3", "  DISPLAY I", "END-PERFORM.");
            assertThat(p.statementText()).isEqualTo("PERFORM VARYING I FROM 1 BY 1 UNTIL I > 3");
            Perform out = (Perform) single("PERFORM P 3 TIMES.");
            assertThat(out.statementText()).isEqualTo("PERFORM P 3 TIMES");
        }

        @Test
        void displayOperandKinds() {
            Display d = (Display) single("DISPLAY 'Total: ' TOTAL 12.50 -3 ZERO SPACES ZEROES.");
            assertThat(d.noAdvancing()).isFalse();
            assertThat(d.operands()).hasSize(7);
            assertThat(d.operands().get(0)).isInstanceOf(StringLiteral.class);
            assertThat(((StringLiteral) d.operands().get(0)).value()).isEqualTo("Total: ");
            assertThat(d.operands().get(1)).isInstanceOf(Identifier.class);
            assertThat(AstEquality.equal(d.operands().get(2), num("12.50"))).isTrue();
            assertThat(AstEquality.equal(d.operands().get(3), num("-3"))).isTrue();
            assertThat(d.operands().get(4)).isEqualTo(new FigurativeOperand(Figurative.ZERO, P, 41));
            assertThat(((FigurativeOperand) d.operands().get(5)).kind()).isEqualTo(Figurative.SPACE);
            assertThat(((FigurativeOperand) d.operands().get(6)).kind()).isEqualTo(Figurative.ZERO);
        }

        @Test
        void displayNoAdvancingForms() {
            assertThat(((Display) single("DISPLAY 'A' WITH NO ADVANCING.")).noAdvancing()).isTrue();
            assertThat(((Display) single("DISPLAY 'A' NO ADVANCING.")).noAdvancing()).isTrue();
            List<Statement> two = statements("DISPLAY A B NO ADVANCING DISPLAY C.");
            assertThat(two).hasSize(2);
            assertThat(((Display) two.get(0)).operands()).hasSize(2);
        }

        @Test
        void acceptStopGobackContinue() {
            List<Statement> s = statements("ACCEPT WS-RATE.", "STOP RUN.", "GOBACK.", "CONTINUE.");
            assertThat(s.get(0)).isInstanceOf(Accept.class);
            assertThat(((Accept) s.get(0)).target().name()).isEqualTo("WS-RATE");
            assertThat(s.get(1)).isInstanceOf(StopRun.class);
            assertThat(s.get(2)).isInstanceOf(Goback.class);
            assertThat(s.get(3)).isInstanceOf(Continue.class);
        }

        @Test
        void severalStatementsInOneSentence() {
            assertThat(statements("ACCEPT A ACCEPT B DISPLAY A B STOP RUN.")).hasSize(4);
        }

        @ParameterizedTest
        @ValueSource(strings = {"EVALUATE", "GO", "ALTER", "STRING", "UNSTRING", "INSPECT", "CALL", "OPEN",
                "CLOSE", "READ", "WRITE", "REWRITE", "DELETE", "START", "SEARCH", "SET", "INITIALIZE", "EXIT"})
        void unsupportedVerbsAreNamed(String verb) {
            UnsupportedFeatureException e = error(proc("DISPLAY 'A'", "   " + verb + " X."),
                    UnsupportedFeatureException.class, P + 1, 11);
            assertThat(e.getMessage()).contains(verb);
        }

        @Test
        void copyInProcedureDivision() {
            error(proc("COPY X."), UnsupportedFeatureException.class, P, 8);
        }

        @Test
        void unknownVerbIsAParseErrorNamingTheWord() {
            ParseException e = error(proc("DISPLAY 'A'.", "  FROBNICATE X."), ParseException.class, P + 1, 10);
            assertThat(e.getMessage()).contains("FROBNICATE");
            error(proc("END-ADD."), ParseException.class, P, 8);
        }

        @Test
        void sectionsAreUnsupportedAtTheSectionName() {
            UnsupportedFeatureException e = error(proc("  MAIN SECTION.", "P1.", "STOP RUN."),
                    UnsupportedFeatureException.class, P, 10);
            assertThat(e.getMessage()).contains("SECTION");
        }

        @Test
        void displayUponAndAcceptFromAreUnsupported() {
            UnsupportedFeatureException upon = error(proc("DISPLAY 'A' UPON CONSOLE."),
                    UnsupportedFeatureException.class, P, 20);
            assertThat(upon.getMessage()).contains("DISPLAY UPON");
            UnsupportedFeatureException from = error(proc("ACCEPT X FROM DATE."),
                    UnsupportedFeatureException.class, P, 17);
            assertThat(from.getMessage()).contains("ACCEPT FROM");
        }

        @Test
        void nextSentenceIsUnsupported() {
            error(proc("IF A = 1 NEXT SENTENCE END-IF."), UnsupportedFeatureException.class, P, 17);
        }

        @Test
        void stopWithoutRun() {
            error(proc("STOP 'X'."), ParseException.class, P, 13);
        }

        @Test
        void qualificationAndSubscriptsAreUnsupported() {
            error(proc("MOVE A OF B TO C."), UnsupportedFeatureException.class, P, 15);
            error(proc("DISPLAY A(1)."), UnsupportedFeatureException.class, P, 17);
        }
    }

    // ====================================================================== MOVE and arithmetic (8.4)

    @Nested
    class Arithmetic {

        @Test
        void moveWithSeveralTargets() {
            Move m = (Move) single("MOVE 5 TO A B C.");
            assertThat(AstEquality.equal(m.source(), num("5"))).isTrue();
            assertThat(m.targets()).extracting(Identifier::name).containsExactly("A", "B", "C");
        }

        @Test
        void moveSources() {
            assertThat(((Move) single("MOVE 'x' TO A.")).source()).isInstanceOf(StringLiteral.class);
            assertThat(((Move) single("MOVE SPACES TO A.")).source()).isInstanceOf(FigurativeOperand.class);
            assertThat(((Move) single("MOVE B TO A.")).source()).isInstanceOf(Identifier.class);
        }

        @Test
        void addTo() {
            AddTo a = (AddTo) single("ADD A 2 TO B ROUNDED C.");
            assertThat(a.addends()).hasSize(2);
            assertThat(a.addends().get(1)).satisfies(o -> assertThat(AstEquality.equal(o, num("2"))).isTrue());
            assertThat(a.targets()).extracting(RoundTarget::name, RoundTarget::rounded)
                    .containsExactly(org.assertj.core.groups.Tuple.tuple("B", true),
                            org.assertj.core.groups.Tuple.tuple("C", false));
        }

        @Test
        void addGiving() {
            AddGiving a = (AddGiving) single("ADD A B GIVING C ROUNDED.");
            assertThat(a.addends()).extracting(o -> ((Identifier) o).name()).containsExactly("A", "B");
            assertThat(a.giving()).isEqualTo(new RoundTarget("C", true, P, 23));
        }

        @Test
        void subtractFrom() {
            SubtractFrom s = (SubtractFrom) single("SUBTRACT 1 A FROM B.");
            assertThat(s.subtrahends()).hasSize(2);
            assertThat(s.target().name()).isEqualTo("B");
            assertThat(s.target().rounded()).isFalse();
        }

        @Test
        void subtractGivingHasMinuendAndGivingField() {
            SubtractGiving s = (SubtractGiving) single("SUBTRACT A FROM B GIVING C ROUNDED.");
            assertThat(s.subtrahends()).extracting(o -> ((Identifier) o).name()).containsExactly("A");
            assertThat(((Identifier) s.minuend()).name()).isEqualTo("B");
            assertThat(s.giving().name()).isEqualTo("C");
            assertThat(s.giving().rounded()).isTrue();
            SubtractGiving lit = (SubtractGiving) single("SUBTRACT A FROM 100 GIVING C.");
            assertThat(AstEquality.equal(lit.minuend(), num("100"))).isTrue();
        }

        @Test
        void multiplyByPutsTheResultInTheSecondOperand() {
            MultiplyBy m = (MultiplyBy) single("MULTIPLY A BY B ROUNDED.");
            assertThat(((Identifier) m.multiplier()).name()).isEqualTo("A");
            assertThat(m.target().name()).isEqualTo("B");
            assertThat(m.target().rounded()).isTrue();
        }

        @Test
        void multiplyGiving() {
            MultiplyGiving m = (MultiplyGiving) single("MULTIPLY 2 BY B GIVING C.");
            assertThat(AstEquality.equal(m.a(), num("2"))).isTrue();
            assertThat(((Identifier) m.b()).name()).isEqualTo("B");
            assertThat(m.giving().name()).isEqualTo("C");
            assertThat(m.giving().rounded()).isFalse();
        }

        @Test
        void divideInto() {
            DivideInto d = (DivideInto) single("DIVIDE 4 INTO B.");
            assertThat(AstEquality.equal(d.divisor(), num("4"))).isTrue();
            assertThat(d.target().name()).isEqualTo("B");
        }

        @Test
        void divideIntoGivingHasDivisorThenDividend() {
            DivideIntoGiving d = (DivideIntoGiving) single("DIVIDE A INTO B GIVING C ROUNDED.");
            assertThat(((Identifier) d.divisor()).name()).isEqualTo("A");
            assertThat(((Identifier) d.dividend()).name()).isEqualTo("B");
            assertThat(d.giving()).isEqualTo(new RoundTarget("C", true, P, 31));
        }

        @Test
        void divideByGivingHasDividendThenDivisor() {
            DivideByGiving d = (DivideByGiving) single("DIVIDE A BY B GIVING C.");
            assertThat(((Identifier) d.dividend()).name()).isEqualTo("A");
            assertThat(((Identifier) d.divisor()).name()).isEqualTo("B");
            assertThat(d.giving().name()).isEqualTo("C");
        }

        @Test
        void roundedAppliesOnlyToTheFieldItFollows() {
            AddTo a = (AddTo) single("ADD 1 TO A B ROUNDED C.");
            assertThat(a.targets()).extracting(RoundTarget::rounded).containsExactly(false, true, false);
        }

        @Test
        void literalReceivingOperandsAreRejected() {
            error(proc("ADD 1 TO 5."), ParseException.class, P, 17);
            error(proc("SUBTRACT 1 FROM 5."), ParseException.class, P, 24);
            error(proc("MULTIPLY 2 BY 3."), ParseException.class, P, 22);
            error(proc("DIVIDE 2 INTO 3."), ParseException.class, P, 22);
            error(proc("ADD 1 GIVING 3."), ParseException.class, P, 21);
            error(proc("MOVE 1 TO 2."), ParseException.class, P, 18);
        }

        @Test
        void sizeErrorAndRemainderAreUnsupported() {
            UnsupportedFeatureException on = error(proc("ADD 1 TO A ON SIZE ERROR DISPLAY 'X'."),
                    UnsupportedFeatureException.class, P, 19);
            assertThat(on.getMessage()).contains("ON SIZE ERROR");
            error(proc("COMPUTE A = 1 SIZE ERROR DISPLAY 'X'."), UnsupportedFeatureException.class, P, 22);
            UnsupportedFeatureException not = error(proc("MULTIPLY 2 BY A NOT ON SIZE ERROR CONTINUE."),
                    UnsupportedFeatureException.class, P, 24);
            assertThat(not.getMessage()).contains("NOT ON SIZE ERROR");
            UnsupportedFeatureException rem = error(proc("DIVIDE A INTO B GIVING C REMAINDER R."),
                    UnsupportedFeatureException.class, P, 33);
            assertThat(rem.getMessage()).contains("REMAINDER");
        }

        @Test
        void missingKeywordsOrOperands() {
            error(proc("MOVE A B."), ParseException.class, P, 15);
            error(proc("ADD A B."), ParseException.class, P, 15);
            error(proc("SUBTRACT A B."), ParseException.class, P, 20);
            error(proc("MULTIPLY A TO B."), ParseException.class, P, 19);
            error(proc("DIVIDE A BY B."), ParseException.class, P, 21);
            error(proc("DIVIDE A C."), ParseException.class, P, 17);
            error(proc("ADD TO B."), ParseException.class, P, 12);
            error(proc("MOVE TO B."), ParseException.class, P, 13);
        }

        @Test
        void unsupportedArithmeticForms() {
            error(proc("ADD CORRESPONDING A TO B."), UnsupportedFeatureException.class, P, 12);
            error(proc("ADD A TO B GIVING C."), UnsupportedFeatureException.class, P, 19);
            error(proc("ADD A B GIVING C D."), UnsupportedFeatureException.class, P, 25);
        }
    }

    // ====================================================================== COMPUTE (8.6)

    @Nested
    class ComputeExpressions {

        @Test
        void computeWithRounded() {
            Compute c = (Compute) single("COMPUTE X ROUNDED = A.");
            assertThat(c.target().name()).isEqualTo("X");
            assertThat(c.rounded()).isTrue();
            assertThat(((Compute) single("COMPUTE X = A.")).rounded()).isFalse();
        }

        @Test
        void multiplicationBindsTighterThanAddition() {
            assertExpr(computeExpr("A + B * C"), bin(BinOp.ADD, id("A"), bin(BinOp.MUL, id("B"), id("C"))));
        }

        @Test
        void subtractionAndDivisionAreLeftAssociative() {
            assertExpr(computeExpr("A - B - C"), bin(BinOp.SUB, bin(BinOp.SUB, id("A"), id("B")), id("C")));
            assertExpr(computeExpr("A / B / C"), bin(BinOp.DIV, bin(BinOp.DIV, id("A"), id("B")), id("C")));
        }

        @Test
        void powerIsRightAssociative() {
            assertExpr(computeExpr("A ** B ** C"), bin(BinOp.POW, id("A"), bin(BinOp.POW, id("B"), id("C"))));
        }

        @Test
        void unaryMinusBindsTighterThanPower() {
            // GnuCOBOL (probe N18c): - A ** 2 is (- A) ** 2, so it is 4 for A = 2.
            assertExpr(computeExpr("- A ** 2"), bin(BinOp.POW, new UnaryMinus(id("A")), num("2")));
            assertExpr(computeExpr("-A ** 2"), bin(BinOp.POW, new UnaryMinus(id("A")), num("2")));
            assertExpr(computeExpr("- (A ** 2)"), new UnaryMinus(bin(BinOp.POW, id("A"), num("2"))));
            assertExpr(computeExpr("(- A) ** 2"), bin(BinOp.POW, new UnaryMinus(id("A")), num("2")));
            assertExpr(computeExpr("- 2 ** 2"), bin(BinOp.POW, new UnaryMinus(num("2")), num("2")));
            assertExpr(computeExpr("- A * B"), bin(BinOp.MUL, new UnaryMinus(id("A")), id("B")));
            assertExpr(computeExpr("A ** - B"), bin(BinOp.POW, id("A"), new UnaryMinus(id("B"))));
        }

        @Test
        void signedLiteralIsALiteral() {
            assertExpr(computeExpr("-2 * A"), bin(BinOp.MUL, num("-2"), id("A")));
        }

        @Test
        void parenthesesGroup() {
            assertExpr(computeExpr("(A + B) * C"), bin(BinOp.MUL, bin(BinOp.ADD, id("A"), id("B")), id("C")));
            assertExpr(computeExpr("A - (B - C)"), bin(BinOp.SUB, id("A"), bin(BinOp.SUB, id("B"), id("C"))));
            assertExpr(computeExpr("(A ** B) ** C"), bin(BinOp.POW, bin(BinOp.POW, id("A"), id("B")), id("C")));
            assertExpr(computeExpr("(- A) ** 2"), bin(BinOp.POW, new UnaryMinus(id("A")), num("2")));
            assertExpr(computeExpr("((((A))))"), id("A"));
        }

        private static String parens(String p) {
            return String.join("", Collections.nCopies(50, p));
        }

        @Test
        void hundredLevelsOfParenthesesAreAccepted() {
            Compute c = (Compute) single("COMPUTE X =", parens("("), parens("("), "A", parens(")"), parens(")") + ".");
            assertExpr(c.expr(), id("A"));
        }

        @Test
        void parenthesisAtDepth101IsRejected() {
            ParseException e = error(proc("COMPUTE X =", parens("("), parens("("), "   (A", parens(")"), parens(")"),
                    ")."), ParseException.class, P + 3, 11);
            assertThat(e.getMessage()).contains("100");
        }

        @Test
        void conditionParenthesesCountTowardsTheSameLimit() {
            error(proc("IF", parens("("), parens("("), "  (A = 1", parens(")"), parens(")"), ") CONTINUE END-IF."),
                    ParseException.class, P + 3, 10);
        }

        @Test
        void functionIsUnsupported() {
            UnsupportedFeatureException e = error(proc("COMPUTE X = FUNCTION SQRT(A)."),
                    UnsupportedFeatureException.class, P, 20);
            assertThat(e.getMessage()).contains("FUNCTION");
        }

        @Test
        void malformedExpressions() {
            error(proc("COMPUTE X = (A + B."), ParseException.class, P, 26);
            error(proc("COMPUTE X = A + ."), ParseException.class, P, 24);
            error(proc("COMPUTE X = A B."), ParseException.class, P, 22);
            error(proc("COMPUTE X = A + B)."), ParseException.class, P, 25);
            error(proc("COMPUTE X = * A."), ParseException.class, P, 20);
            error(proc("COMPUTE X + A."), ParseException.class, P, 18);
            error(proc("COMPUTE X EQUAL A."), UnsupportedFeatureException.class, P, 18);
        }

        @Test
        void deepNonParenthesisedChainsAreBounded() {
            List<String> lines = new java.util.ArrayList<>(List.of("COMPUTE X ="));
            lines.addAll(Collections.nCopies(200, "A + A + A + A + A + A + A + A + A + A + A + A + A + A + A +"));
            lines.add("A.");
            ParseException e = (ParseException) error(proc(lines.toArray(String[]::new)));
            assertThat(e.getMessage()).contains("nested");
        }
    }

    // ====================================================================== IF and conditions (8.8)

    @Nested
    class Conditions {

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
                "A = B                         | EQ",
                "A > B                         | GT",
                "A < B                         | LT",
                "A >= B                        | GE",
                "A <= B                        | LE",
                "A NOT = B                     | NE",
                "A IS NOT = B                  | NE",
                "A EQUAL B                     | EQ",
                "A IS EQUAL TO B               | EQ",
                "A EQUAL TO B                  | EQ",
                "A IS NOT EQUAL TO B           | NE",
                "A NOT EQUAL B                 | NE",
                "A GREATER B                   | GT",
                "A IS GREATER THAN B           | GT",
                "A GREATER THAN B              | GT",
                "A LESS B                      | LT",
                "A IS LESS THAN B              | LT",
                "A IS = B                      | EQ",
                "A NOT > B                     | LE",
                "A IS NOT GREATER THAN B       | LE",
                "A NOT < B                     | GE",
                "A NOT LESS THAN B             | GE",
                "A NOT >= B                    | LT",
                "A NOT <= B                    | GT",
        })
        void relationalFormsMapToSymbolicNodes(String text, RelOp op) {
            assertCond(ifCondition(text), rel(id("A"), op, id("B")));
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
                "A IS POSITIVE     | POSITIVE | false",
                "A POSITIVE        | POSITIVE | false",
                "A IS NEGATIVE     | NEGATIVE | false",
                "A IS ZERO         | ZERO     | false",
                "A ZERO            | ZERO     | false",
                "A IS NOT POSITIVE | POSITIVE | true",
                "A NOT NEGATIVE    | NEGATIVE | true",
                "A IS NOT ZERO     | ZERO     | true",
        })
        void signConditions(String text, Sign sign, boolean negated) {
            assertCond(ifCondition(text), new SignCondition(id("A"), sign, negated));
        }

        @Test
        void expressionsOnEitherSide() {
            assertCond(ifCondition("A + 1 > B * 2"),
                    rel(bin(BinOp.ADD, id("A"), num("1")), RelOp.GT, bin(BinOp.MUL, id("B"), num("2"))));
            assertCond(ifCondition("(A + 1) * 2 = B"),
                    rel(bin(BinOp.MUL, bin(BinOp.ADD, id("A"), num("1")), num("2")), RelOp.EQ, id("B")));
            assertCond(ifCondition("A - B IS NEGATIVE"),
                    new SignCondition(bin(BinOp.SUB, id("A"), id("B")), Sign.NEGATIVE, false));
        }

        @Test
        void literalsAndFigurativesAsOperands() {
            assertCond(ifCondition("GRADE = 'A'"), rel(id("GRADE"), RelOp.EQ, new StringLiteral("A")));
            assertCond(ifCondition("X = ZERO"), rel(id("X"), RelOp.EQ, new FigurativeOperand(Figurative.ZERO)));
            assertCond(ifCondition("NAME = SPACES"), rel(id("NAME"), RelOp.EQ, new FigurativeOperand(Figurative.SPACE)));
        }

        @Test
        void notBindsTighterThanAndWhichBindsTighterThanOr() {
            Condition a = rel(id("A"), RelOp.EQ, num("1"));
            Condition b = rel(id("B"), RelOp.EQ, num("2"));
            Condition c = rel(id("C"), RelOp.EQ, num("3"));
            assertCond(ifCondition("A = 1 OR B = 2 AND C = 3"), new Or(a, new And(b, c)));
            assertCond(ifCondition("A = 1 AND B = 2 OR C = 3"), new Or(new And(a, b), c));
            assertCond(ifCondition("NOT A = 1 AND B = 2"), new And(new Not(a), b));
            assertCond(ifCondition("A = 1 AND NOT B = 2"), new And(a, new Not(b)));
            assertCond(ifCondition("A = 1 OR B = 2 OR C = 3"), new Or(new Or(a, b), c));
        }

        @Test
        void parenthesisedConditions() {
            Condition a = rel(id("A"), RelOp.EQ, num("1"));
            Condition b = rel(id("B"), RelOp.EQ, num("2"));
            Condition c = rel(id("C"), RelOp.EQ, num("3"));
            assertCond(ifCondition("(A = 1 OR B = 2) AND C = 3"), new And(new Or(a, b), c));
            assertCond(ifCondition("NOT (A = 1 AND B = 2)"), new Not(new And(a, b)));
            assertCond(ifCondition("((A = 1))"), a);
            assertCond(ifCondition("(A ZERO)"), new SignCondition(id("A"), Sign.ZERO, false));
            assertCond(ifCondition("A = 1 OR ZERO = B"), new Or(a, rel(new FigurativeOperand(Figurative.ZERO), RelOp.EQ, id("B"))));
        }

        @Test
        void ifWithThenAndElse() {
            If s = (If) single("IF A > 1 THEN DISPLAY 'BIG'", "ELSE DISPLAY 'SMALL' DISPLAY 'X'", "END-IF.");
            assertThat(s.thenBranch()).hasSize(1);
            assertThat(s.elseBranch()).hasSize(2);
            If noElse = (If) single("IF A > 1 DISPLAY 'BIG'.");
            assertThat(noElse.elseBranch()).isEmpty();
        }

        @Test
        void nestedIfClosedByEndIf() {
            List<Statement> s = statements(
                    "IF A = 1",
                    "   IF B = 2",
                    "      DISPLAY 'AB'",
                    "   END-IF",
                    "   DISPLAY 'A'",
                    "END-IF",
                    "DISPLAY 'ALWAYS'.");
            assertThat(s).hasSize(2);
            If outer = (If) s.get(0);
            assertThat(outer.thenBranch()).hasSize(2);
            assertThat(outer.thenBranch().get(0)).isInstanceOf(If.class);
        }

        @Test
        void periodClosesAllOpenIfs() {
            Program p = parse(proc(
                    "IF A = 1",
                    "   IF B = 2",
                    "      DISPLAY 'AB'",
                    "   ELSE",
                    "      DISPLAY 'A-NOT-B'.",
                    "DISPLAY 'NEXT SENTENCE'."));
            assertThat(p.leadingStatements()).hasSize(2);
            If outer = (If) p.leadingStatements().get(0);
            assertThat(outer.elseBranch()).isEmpty();
            If inner = (If) outer.thenBranch().get(0);
            assertThat(inner.elseBranch()).hasSize(1);
        }

        @Test
        void danglingElseAttachesToTheInnermostIfWithoutElse() {
            If outer = (If) single("IF A = 1 IF B = 2 DISPLAY 'X' ELSE DISPLAY 'Y' ELSE DISPLAY 'Z'.");
            If inner = (If) outer.thenBranch().get(0);
            assertThat(inner.elseBranch()).hasSize(1);
            assertThat(outer.elseBranch()).hasSize(1);
        }

        @Test
        void abbreviatedCombinedConditionsAreUnsupported() {
            UnsupportedFeatureException e = error(proc("IF A = 1 OR 2 DISPLAY 'X'."),
                    UnsupportedFeatureException.class, P, 20);
            assertThat(e.getMessage()).contains("Abbreviated");
            error(proc("IF A = 1 OR > 2 DISPLAY 'X'."), UnsupportedFeatureException.class, P, 20);
            error(proc("IF A = 1 AND NOT = 2 DISPLAY 'X'."), UnsupportedFeatureException.class, P, 21);
            error(proc("IF A > 1 AND < 9 DISPLAY 'X'."), UnsupportedFeatureException.class, P, 21);
            error(proc("IF A = 1 AND NOT 2 DISPLAY 'X'."), UnsupportedFeatureException.class, P, 25);
        }

        @Test
        void twoElsesAreRejectedAtTheSecondElse() {
            ParseException e = error(proc("IF A = 1 DISPLAY 'X' ELSE DISPLAY 'Y' ELSE DISPLAY 'Z'."),
                    ParseException.class, P, 46);
            assertThat(e.getMessage()).contains("ELSE");
        }

        @Test
        void unmatchedEndIf() {
            ParseException e = error(proc("DISPLAY 'X' END-IF."), ParseException.class, P, 20);
            assertThat(e.getMessage()).contains("END-IF");
            error(proc("IF A = 1 DISPLAY 'X'.", "END-IF."), ParseException.class, P + 1, 8);
        }

        @Test
        void malformedConditions() {
            error(proc("IF A DISPLAY 'X'."), ParseException.class, P, 13);
            error(proc("IF A = DISPLAY 'X'."), ParseException.class, P, 15);
            error(proc("IF (A = 1 DISPLAY 'X'."), ParseException.class, P, 18);
            error(proc("IF A > 1 OR DISPLAY 'X'."), ParseException.class, P, 20);
            error(proc("IF A GREATER THAN OR EQUAL TO B CONTINUE."), UnsupportedFeatureException.class, P, 13);
        }

        @Test
        void deeplyNestedIfsAreBounded() {
            List<String> lines = new java.util.ArrayList<>(Collections.nCopies(30, "IF A = 1 IF A = 1 IF A = 1 IF A = 1 IF A = 1"));
            lines.add("CONTINUE.");
            ParseException e = (ParseException) error(proc(lines.toArray(String[]::new)));
            assertThat(e.getMessage()).contains("nested");
        }
    }

    // ====================================================================== PERFORM (8.10)

    @Nested
    class Performs {

        private Perform perform(String text) {
            return (Perform) single(text);
        }

        @Test
        void outOfLineSimple() {
            Perform p = perform("PERFORM CALC-PARA.");
            assertThat(p.paragraph()).map(Identifier::name).contains("CALC-PARA");
            assertThat(p.kind()).isEqualTo(new PerformOnce());
            assertThat(p.inlineBody()).isEmpty();
        }

        @Test
        void outOfLineTimes() {
            Perform lit = perform("PERFORM P 3 TIMES.");
            assertThat(lit.kind()).isInstanceOf(PerformTimes.class);
            assertThat(AstEquality.equal(((PerformTimes) lit.kind()).count(), num("3"))).isTrue();
            Perform ident = perform("PERFORM P N TIMES.");
            assertThat(((Identifier) ((PerformTimes) ident.kind()).count()).name()).isEqualTo("N");
            assertThat(ident.paragraph()).map(Identifier::name).contains("P");
        }

        @Test
        void outOfLineUntil() {
            Perform p = perform("PERFORM P UNTIL X > 10.");
            assertCond(((PerformUntil) p.kind()).until(), rel(id("X"), RelOp.GT, num("10")));
            Perform withTest = perform("PERFORM P WITH TEST BEFORE UNTIL X > 10.");
            assertThat(withTest.kind()).isInstanceOf(PerformUntil.class);
        }

        @Test
        void outOfLineVarying() {
            Perform p = perform("PERFORM P VARYING I FROM 1 BY 2 UNTIL I > 9.");
            PerformVarying v = (PerformVarying) p.kind();
            assertThat(v.control().name()).isEqualTo("I");
            assertThat(AstEquality.equal(v.from(), num("1"))).isTrue();
            assertThat(AstEquality.equal(v.by(), num("2"))).isTrue();
            assertCond(v.until(), rel(id("I"), RelOp.GT, num("9")));
            assertThat(perform("PERFORM P WITH TEST BEFORE VARYING I FROM A BY B UNTIL I > 9.").kind())
                    .isInstanceOf(PerformVarying.class);
        }

        @Test
        void inlineTimes() {
            Perform lit = perform("PERFORM 3 TIMES DISPLAY 'X' END-PERFORM.");
            assertThat(lit.isInline()).isTrue();
            assertThat(lit.inlineBody()).hasSize(1);
            Perform ident = perform("PERFORM N TIMES DISPLAY 'X' DISPLAY 'Y' END-PERFORM.");
            assertThat(((Identifier) ((PerformTimes) ident.kind()).count()).name()).isEqualTo("N");
            assertThat(ident.inlineBody()).hasSize(2);
        }

        @Test
        void inlineUntil() {
            Perform p = perform("PERFORM UNTIL X > 3 ADD 1 TO X END-PERFORM.");
            assertThat(p.isInline()).isTrue();
            assertThat(p.inlineBody()).singleElement().isInstanceOf(AddTo.class);
            assertThat(perform("PERFORM WITH TEST BEFORE UNTIL X > 3 ADD 1 TO X END-PERFORM.").inlineBody()).hasSize(1);
        }

        @Test
        void inlineVarying() {
            Perform p = perform("PERFORM VARYING I FROM 1 BY 1 UNTIL I > 5 DISPLAY I END-PERFORM.");
            assertThat(p.kind()).isInstanceOf(PerformVarying.class);
            assertThat(p.inlineBody()).hasSize(1);
        }

        @Test
        void emptyInlineBodyIsAllowed() {
            assertThat(perform("PERFORM 3 TIMES END-PERFORM.").inlineBody()).isEmpty();
        }

        @Test
        void inlinePerformInsideIfAndIfInsideInlinePerform() {
            If s = (If) single("IF A = 1 PERFORM 2 TIMES DISPLAY 'X' END-PERFORM", "ELSE DISPLAY 'Y' END-IF.");
            assertThat(s.thenBranch()).singleElement().isInstanceOf(Perform.class);
            assertThat(s.elseBranch()).hasSize(1);

            Perform p = (Perform) single("PERFORM UNTIL X > 3 IF X = 1 DISPLAY 'ONE' END-IF", "ADD 1 TO X END-PERFORM.");
            assertThat(p.inlineBody()).hasSize(2);
            assertThat(p.inlineBody().get(0)).isInstanceOf(If.class);
        }

        @Test
        void nestedInlinePerforms() {
            Perform p = (Perform) single("PERFORM 2 TIMES PERFORM 3 TIMES DISPLAY 'X'", "END-PERFORM END-PERFORM.");
            assertThat(((Perform) p.inlineBody().get(0)).inlineBody()).hasSize(1);
        }

        @Test
        void periodInsideInlinePerform() {
            ParseException e = error(proc("PERFORM 3 TIMES", "   DISPLAY 'X'.", "END-PERFORM."),
                    ParseException.class, P + 1, 22);
            assertThat(e.getMessage()).contains("END-PERFORM");
            error(proc("PERFORM UNTIL X > 1 IF A = 1 DISPLAY 'X'.", "END-PERFORM."), ParseException.class, P, 48);
        }

        @Test
        void unmatchedEndPerform() {
            ParseException e = error(proc("DISPLAY 'X' END-PERFORM."), ParseException.class, P, 20);
            assertThat(e.getMessage()).contains("END-PERFORM");
            error(proc("PERFORM P END-PERFORM."), ParseException.class, P, 18);
        }

        @Test
        void endPerformWhileAnIfIsOpen() {
            error(proc("PERFORM UNTIL X > 1 IF A = 1 DISPLAY 'X' END-PERFORM."), ParseException.class, P, 49);
        }

        @Test
        void missingEndPerform() {
            error(proc("IF A = 1 PERFORM 2 TIMES DISPLAY 'X' END-IF."), ParseException.class, P, 45);
        }

        @Test
        void unsupportedPerformForms() {
            UnsupportedFeatureException thru = error(proc("PERFORM A THRU B."), UnsupportedFeatureException.class, P, 18);
            assertThat(thru.getMessage()).contains("THRU");
            UnsupportedFeatureException through = error(proc("PERFORM A THROUGH B."), UnsupportedFeatureException.class, P, 18);
            assertThat(through.getMessage()).contains("THROUGH");
            UnsupportedFeatureException after = error(proc("PERFORM A WITH TEST AFTER UNTIL X > 1."),
                    UnsupportedFeatureException.class, P, 18);
            assertThat(after.getMessage()).contains("TEST AFTER");
            error(proc("PERFORM WITH TEST AFTER UNTIL X > 1 CONTINUE END-PERFORM."),
                    UnsupportedFeatureException.class, P, 16);
            UnsupportedFeatureException varyingAfter = error(
                    proc("PERFORM A VARYING I FROM 1 BY 1 UNTIL I > 2 AFTER J FROM 1 BY 1 UNTIL J > 2."),
                    UnsupportedFeatureException.class, P, 52);
            assertThat(varyingAfter.getMessage()).contains("AFTER");
        }

        @Test
        void malformedPerforms() {
            error(proc("PERFORM."), ParseException.class, P, 15);
            error(proc("PERFORM 3 DISPLAY 'X' END-PERFORM."), ParseException.class, P, 18);
            error(proc("PERFORM P VARYING I 1 BY 1 UNTIL I > 3."), ParseException.class, P, 28);
            error(proc("PERFORM P VARYING I FROM 1 UNTIL I > 3."), ParseException.class, P, 35);
            error(proc("PERFORM 2.5 TIMES CONTINUE END-PERFORM."), ParseException.class, P, 16);
            error(proc("PERFORM DISPLAY 'X' END-PERFORM."), UnsupportedFeatureException.class, P, 16);
        }
    }
}
