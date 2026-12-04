package dev.seance.core.translate;

import static dev.seance.core.translate.TranslatorTestSupport.java;
import static dev.seance.core.translate.TranslatorTestSupport.source;
import static dev.seance.core.translate.TranslatorTestSupport.translate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import dev.seance.core.Seance;
import dev.seance.core.TranslationException;
import dev.seance.core.TranslationResult;

/** The emitted Java for each statement and condition form; the design's mapping tables are the oracle. */
class JavaEmitterTest {

    private static void assertCompiles(String... procedure) {
        RunHarness.compile(translate(procedure)).close();
    }

    // ====================================================================== class layout (8.1 to 8.8)

    @Nested
    class Layout {

        private final List<String> data = List.of(
                "01 WS-LOAN.",
                "   05 WS-PRINCIPAL PIC 9(7)V99 VALUE ZERO.",
                "   05 WS-SIGNED PIC S99 VALUE -5.",
                "   05 WS-RATE PIC V99 VALUE 0.5.",
                "77 WS-TITLE PIC X(20) VALUE 'SIMPLE INTEREST'.",
                "77 WS-BLANK PIC X(4).",
                "77 WS-SPACES PIC X(3) VALUE SPACES.",
                "77 WS-ZEROS PIC X(3) VALUE ZEROS.");

        private String text() {
            return java(data, "FIRST-PARA.", "  DISPLAY WS-TITLE.", "SECOND-PARA.", "  STOP RUN.");
        }

        @Test
        void oneFinalPublicClassWithOnlyTheRuntimeImport() {
            String java = text();
            assertThat(java).startsWith("import dev.seance.runtime.*;\n");
            assertThat(java).contains("public final class Demo {");
            assertThat(java.lines().filter(l -> l.startsWith("import ")).toList())
                    .containsExactly("import dev.seance.runtime.*;");
        }

        @Test
        void oneFieldPerElementaryItemWithItsInitializer() {
            String java = text();
            assertThat(java).contains(
                    "private final CobolNumeric wsPrincipal = new CobolNumeric(7, 2, false);",
                    "private final CobolNumeric wsSigned = new CobolNumeric(2, 0, true, \"-5\");",
                    "private final CobolNumeric wsRate = new CobolNumeric(0, 2, false, \"0.5\");",
                    "private final CobolAlphanumeric wsTitle = new CobolAlphanumeric(20, \"SIMPLE INTEREST\");",
                    "private final CobolAlphanumeric wsBlank = new CobolAlphanumeric(4);",
                    "private final CobolAlphanumeric wsSpaces = new CobolAlphanumeric(3);",
                    "private final CobolAlphanumeric wsZeros = new CobolAlphanumeric(3, \"000\");");
            assertThat(java).doesNotContain("wsLoan");
        }

        @Test
        void groupsAndFieldsGetCommentsWithTheirLineNumbers() {
            String java = text();
            assertThat(java).contains(
                    "// L5: 01 WS-LOAN (group)",
                    "// L6: 05 WS-PRINCIPAL PIC 9(7)V9(2) VALUE ZERO",
                    "// L7: 05 WS-SIGNED PIC S9(2) VALUE -5",
                    "// L8: 05 WS-RATE PIC V9(2) VALUE 0.5",
                    "// L9: 77 WS-TITLE PIC X(20) VALUE 'SIMPLE INTEREST'");
        }

        @Test
        void mainCatchesStopRunAndRunCallsParagraphsInSourceOrder() {
            String java = text();
            assertThat(java).contains(
                    "    public static void main(String[] args) {\n"
                            + "        try {\n"
                            + "            new Demo().run();\n"
                            + "        } catch (StopRun stop) {\n"
                            + "            // STOP RUN or GOBACK ended the program.\n"
                            + "        }\n"
                            + "    }\n");
            assertThat(java).contains("    private void run() {\n        firstPara();\n        secondPara();\n    }\n");
            assertThat(java.indexOf("private void firstPara()")).isLessThan(java.indexOf("private void secondPara()"));
        }

        @Test
        void leadingStatementsBecomeProcedureStartAndRunFirst() {
            String java = java("DISPLAY 'FIRST'", "PERFORM P1.", "P1.", "  DISPLAY 'SECOND'.");
            assertThat(java).contains("private void procedureStart() {");
            assertThat(java).contains("    private void run() {\n        procedureStart();\n        p1();\n    }\n");
        }

        @Test
        void aProgramWithoutLeadingStatementsHasNoProcedureStart() {
            assertThat(java("P1.", "  CONTINUE.")).doesNotContain("procedureStart");
        }

        @Test
        void everyStatementIsPrecededByItsLineAndText() {
            String java = java("P1.", "  MOVE 5 TO NUM", "  ADD 1 TO NUM.");
            assertThat(java).contains("// L14: P1.", "// L15: MOVE 5 TO NUM", "// L16: ADD 1 TO NUM");
        }

        @Test
        void usesFourSpaceIndentationAndNewlineEndings() {
            String java = java("P1.", "  IF NUM > 1", "    DISPLAY 'X'", "  END-IF.");
            assertThat(java).doesNotContain("\r").doesNotContain("\t").endsWith("}\n");
            assertThat(java).contains("        if (num.value().compareTo(CobolMath.decimal(\"1\")) > 0) {\n"
                    + "            // L16: DISPLAY 'X'\n"
                    + "            CobolIO.display(\"X\");\n"
                    + "        }\n");
        }

        @Test
        void aValueThatDoesNotFitIsStoredByTheConstructorWithAWarning() {
            List<String> longValues = List.of(
                    "77 A PIC 99 VALUE 123.", "77 B PIC X(3) VALUE 'ABCDE'.", "77 C PIC 9V9 VALUE 1.25.",
                    "77 D PIC 99 VALUE 99.");
            TranslationResult r = Seance.translate(source(longValues, "STOP RUN."));
            assertThat(r.javaSource()).contains("new CobolNumeric(2, 0, false, \"123\")",
                    "new CobolAlphanumeric(3, \"ABCDE\")", "new CobolNumeric(1, 1, false, \"1.25\")");
            assertThat(r.warnings()).containsExactly(
                    "Line 5: VALUE 123 of A does not fit PIC 9(2); GnuCOBOL keeps 23",
                    "Line 6: VALUE 'ABCDE' of B does not fit PIC X(3); GnuCOBOL keeps 'ABC'",
                    "Line 7: VALUE 1.25 of C does not fit PIC 9(1)V9(1); GnuCOBOL keeps 1.2");
        }
    }

    // ====================================================================== escaping (16.2 to 16.4)

    @Nested
    class Escaping {

        @Test
        void aUnicodeEscapeInACommentCannotChangeTheProgram() {
            // A unicode escape for a line feed would end the comment line; the writer doubles the backslash.
            String java = java("P1.", "  DISPLAY '\\u000a'.");
            assertThat(java).contains("// L15: DISPLAY '\\\\u000a'");
            assertThat(java).contains("CobolIO.display(\"\\\\u000a\");");
            assertCompiles("P1.", "  DISPLAY '\\u000a'.");
        }

        @Test
        void quotesBackslashesAndControlCharactersReachTheRuntimeUnchanged() {
            String java = java("P1.", "  DISPLAY 'SAY \"HI\" \\ BYE'.");
            assertThat(java).contains("CobolIO.display(\"SAY \\\"HI\\\" \\\\ BYE\");");
            assertThat(TranslatorTestSupport.run("", "P1.", "  DISPLAY 'SAY \"HI\" \\ BYE'."))
                    .isEqualTo("SAY \"HI\" \\ BYE\n");
        }

        @Test
        void aDoubledApostropheIsOneApostrophe() {
            assertThat(TranslatorTestSupport.run("", "P1.", "  DISPLAY 'IT''S'.")).isEqualTo("IT'S\n");
        }

        @ParameterizedTest
        @CsvSource({"0,\\000", "1,\\001", "9,\\t", "10,\\n", "13,\\r", "34,\\\"", "92,\\\\", "127,\\u007f", "128,\\u0080",
                "255,\\u00ff", "65,A"})
        void javaStringEscapesByCharacterCode(int code, String expected) {
            assertThat(SourceWriter.javaString(String.valueOf((char) code))).isEqualTo("\"" + expected + "\"");
        }

        @Test
        void commentTextNeverContainsALoneBackslashOrControlCharacter() {
            assertThat(SourceWriter.comment("A\\u0041\t\u00e9")).isEqualTo("A\\\\u0041??");
        }

        @Test
        void nonAsciiLiteralsBecomeTheirUtf8BytesWithAWarning() {
            TranslationResult r = Seance.translate(source("P1.", "  DISPLAY 'caf\u00e9'."));
            assertThat(r.javaSource()).contains("CobolIO.display(\"caf\\u00c3\\u00a9\");");
            assertThat(r.warnings()).containsExactly(
                    "Line 15: a literal contains non-ASCII characters; they are written as their UTF-8 bytes");
        }
    }

    // ====================================================================== MOVE, DISPLAY, ACCEPT (9)

    @Nested
    class MoveDisplayAccept {

        static Stream<Arguments> moves() {
            return Stream.of(
                    Arguments.of("MOVE NUM TO SNUM", "snum.store(num.value());"),
                    Arguments.of("MOVE 12.5 TO DEC", "dec.store(CobolMath.decimal(\"12.5\"));"),
                    Arguments.of("MOVE -3 TO SNUM", "snum.store(CobolMath.decimal(\"-3\"));"),
                    Arguments.of("MOVE ZERO TO NUM", "num.store(CobolMath.ZERO);"),
                    Arguments.of("MOVE TXT TO ALPHA", "alpha.store(txt.value());"),
                    Arguments.of("MOVE 'DONE' TO TXT", "txt.store(\"DONE\");"),
                    Arguments.of("MOVE SPACES TO TXT", "txt.fill(' ');"),
                    Arguments.of("MOVE ZERO TO TXT", "txt.fill('0');"),
                    Arguments.of("MOVE CNT TO TXT", "txt.store(cnt.digits());"),
                    Arguments.of("MOVE 007 TO TXT", "txt.store(\"007\");"),
                    Arguments.of("MOVE 42 TO TXT", "txt.store(\"42\");"));
        }

        @ParameterizedTest(name = "[{index}] {0}")
        @MethodSource("moves")
        void moveForms(String statement, String expected) {
            assertThat(java("P1.", "  " + statement + ".")).contains(expected);
        }
        @Test
        void severalReceivingFieldsAreMovedInSourceOrder() {
            String java = java("P1.", "  MOVE CNT TO NUM SNUM DEC.");
            assertThat(java).contains("num.store(cnt.value());\n        snum.store(cnt.value());\n"
                    + "        dec.store(cnt.value());");
        }

        @Test
        void displayOperandsKeepTheirKindsAndOrder() {
            assertThat(java("P1.", "  DISPLAY 'A' NUM 12.50 -3 007 ZERO SPACES TXT."))
                    .contains("CobolIO.display(\"A\", num, \"12.50\", \"-3\", \"007\", \"0\", \" \", txt);");
        }

        @Test
        void noAdvancingUsesTheOtherMethod() {
            assertThat(java("P1.", "  DISPLAY 'X' WITH NO ADVANCING.")).contains("CobolIO.displayNoAdvancing(\"X\");");
            assertThat(java("P1.", "  DISPLAY 'X'.")).contains("CobolIO.display(\"X\");");
        }

        @Test
        void acceptCallsAcceptIntoWithTheField() {
            String java = java("P1.", "  ACCEPT NUM", "  ACCEPT TXT.");
            assertThat(java).contains("CobolIO.acceptInto(num);", "CobolIO.acceptInto(txt);");
        }
    }

    // ====================================================================== arithmetic (10)

    @Nested
    class Arithmetic {

        @ParameterizedTest(name = "[{index}] {0}")
        @CsvSource(delimiter = '|', value = {
                "ADD NUM CNT TO SNUM|snum.store(snum.value().add(num.value().add(cnt.value())));",
                "ADD 1 TO CNT|cnt.store(cnt.value().add(CobolMath.decimal(\"1\")));",
                "ADD NUM 2 GIVING DEC|dec.store(num.value().add(CobolMath.decimal(\"2\")));",
                "ADD NUM CNT TO DEC ROUNDED|dec.storeRounded(dec.value().add(num.value().add(cnt.value())));",
                "SUBTRACT NUM CNT FROM SNUM|snum.store(snum.value().subtract(num.value().add(cnt.value())));",
                "SUBTRACT NUM FROM SNUM GIVING DEC|dec.store(snum.value().subtract(num.value()));",
                "SUBTRACT NUM CNT FROM SNUM GIVING DEC|dec.store(snum.value().subtract(num.value().add(cnt.value())));",
                "MULTIPLY NUM BY SNUM|snum.store(num.value().multiply(snum.value()));",
                "MULTIPLY NUM BY SNUM GIVING DEC|dec.store(num.value().multiply(snum.value()));",
                "MULTIPLY 2 BY DEC ROUNDED|dec.storeRounded(CobolMath.decimal(\"2\").multiply(dec.value()));",
        })
        void forms(String statement, String expected) {
            assertThat(java("P1.", "  " + statement + ".")).contains(expected);
        }

        @ParameterizedTest(name = "[{index}] {0}")
        @CsvSource(delimiter = '|', value = {
                "DIVIDE 4 INTO SNUM|snum.store(CobolMath.divide(snum.value(), CobolMath.decimal(\"4\")));",
                "DIVIDE 4 INTO SNUM GIVING DEC|dec.store(CobolMath.divide(snum.value(), CobolMath.decimal(\"4\")));",
                "DIVIDE SNUM BY 4 GIVING DEC|dec.store(CobolMath.divide(snum.value(), CobolMath.decimal(\"4\")));",
                "DIVIDE 4 BY 8 GIVING DEC ROUNDED|dec.storeRounded(CobolMath.divide(CobolMath.decimal(\"4\"), "
                        + "CobolMath.decimal(\"8\")));",
        })
        void divideRolesWithALiteralDivisorNeedNoGuard(String statement, String expected) {
            String java = java("P1.", "  " + statement + ".");
            assertThat(java).contains(expected).doesNotContain("SizeError");
        }

        @ParameterizedTest(name = "[{index}] {0}")
        @CsvSource(delimiter = '|', value = {
                "DIVIDE CNT INTO SNUM|snum.store(CobolMath.divide(snum.value(), cnt.value()));",
                "DIVIDE CNT INTO NUM GIVING DEC|dec.store(CobolMath.divide(num.value(), cnt.value()));",
                "DIVIDE NUM BY CNT GIVING DEC|dec.store(CobolMath.divide(num.value(), cnt.value()));",
                "DIVIDE 4 BY 0 GIVING DEC|dec.store(CobolMath.divide(CobolMath.decimal(\"4\"), "
                        + "CobolMath.decimal(\"0\")));",
        })
        void divisionByAMaybeZeroValueIsGuarded(String statement, String call) {
            String java = java("P1.", "  " + statement + ".");
            assertThat(java).contains("try {", call, "} catch (SizeError ignored) {", "keeps its value, as in GnuCOBOL");
        }

        @Test
        void addToSeveralFieldsReadsTheAddendsAgainForEach() {
            String java = java("P1.", "  ADD NUM 1 TO SNUM DEC ROUNDED.");
            assertThat(java).contains(
                    "snum.store(snum.value().add(num.value().add(CobolMath.decimal(\"1\"))));\n"
                            + "        dec.storeRounded(dec.value().add(num.value().add(CobolMath.decimal(\"1\"))));");
        }

        @Test
        void roundedAppliesOnlyToTheFieldItFollows() {
            String java = java("P1.", "  ADD 1 TO NUM ROUNDED SNUM.");
            assertThat(java).contains("num.storeRounded(", "snum.store(snum.value()");
        }

        @ParameterizedTest(name = "[{index}] COMPUTE DEC = {0}")
        @CsvSource(delimiter = '|', value = {
                "(NUM + CNT) * SNUM|num.value().add(cnt.value()).multiply(snum.value())",
                "NUM + CNT * SNUM|num.value().add(cnt.value().multiply(snum.value()))",
                "NUM - (CNT - SNUM)|num.value().subtract(cnt.value().subtract(snum.value()))",
                "NUM - CNT - SNUM|num.value().subtract(cnt.value()).subtract(snum.value())",
                "(- NUM) ** 2|CobolMath.power(num.value().negate(), 2L)",
                "- NUM ** 2|CobolMath.power(num.value().negate(), 2L)",
                "- (NUM ** 2)|CobolMath.power(num.value(), 2L).negate()",
                "NUM / CNT|CobolMath.divide(num.value(), cnt.value())",
                "NUM / CNT / SNUM|CobolMath.divide(CobolMath.divide(num.value(), cnt.value()), snum.value())",
                "-NUM|num.value().negate()",
                "1.5 * ZERO|CobolMath.decimal(\"1.5\").multiply(CobolMath.ZERO)",
        })
        void computeGroupingFollowsTheAst(String expression, String expected) {
            assertThat(java("P1.", "  COMPUTE DEC = " + expression + ".")).contains("dec.store(" + expected + ");");
        }

        @Test
        void computeRoundedUsesStoreRounded() {
            assertThat(java("P1.", "  COMPUTE DEC ROUNDED = NUM + 1.")).contains("dec.storeRounded(");
        }

        @ParameterizedTest(name = "[{index}] {0}")
        @CsvSource(delimiter = '|', value = {
                "2 ** 10|CobolMath.decimal(\"1024\")",
                "2 ** 64|CobolMath.decimal(\"0\")",
                "3 ** 40|CobolMath.decimal(\"-6289078614652622815\")",
                "(1 + 1) ** 64|CobolMath.decimal(\"0\")",
                "0 ** 0|CobolMath.decimal(\"1\")",
                "1.5 ** 2|CobolMath.power(CobolMath.decimal(\"1.5\"), 2L)",
                "2.0 ** 64|CobolMath.power(CobolMath.decimal(\"2.0\"), 64L)",
                "NUM ** 3|CobolMath.power(num.value(), 3L)",
        })
        void integerLiteralPowersAreFoldedLikeGnuCobol(String expression, String expected) {
            assertThat(java("P1.", "  COMPUTE DEC = " + expression + ".")).contains("dec.store(" + expected + ");");
        }

        @Test
        void computeWithADivisionByAVariableIsGuardedAndTheStoreIsInsideTheTry() {
            String java = java("P1.", "  COMPUTE DEC = NUM * 100 / CNT.");
            assertThat(java).contains("try {\n            dec.store(CobolMath.divide(num.value()");
            assertThat(java).contains("catch (SizeError ignored)");
        }

        @Test
        void computeWithADivisionByANonZeroLiteralIsNotGuarded() {
            assertThat(java("P1.", "  COMPUTE DEC = NUM / 100.")).doesNotContain("SizeError");
        }
    }

    // ====================================================================== IF and conditions (11)

    @Nested
    class Conditions {

        private String ifBody(String condition) {
            return java("P1.", "  IF " + condition, "    DISPLAY 'T'", "  END-IF.");
        }

        @ParameterizedTest(name = "[{index}] IF {0}")
        @CsvSource(delimiter = '|', value = {
                "NUM = 5|num.value().compareTo(CobolMath.decimal(\"5\")) == 0",
                "NUM NOT = 5|num.value().compareTo(CobolMath.decimal(\"5\")) != 0",
                "NUM > CNT|num.value().compareTo(cnt.value()) > 0",
                "NUM < CNT|num.value().compareTo(cnt.value()) < 0",
                "NUM >= CNT|num.value().compareTo(cnt.value()) >= 0",
                "NUM <= CNT|num.value().compareTo(cnt.value()) <= 0",
                "NUM NOT > CNT|num.value().compareTo(cnt.value()) <= 0",
                "NUM EQUAL TO 3|num.value().compareTo(CobolMath.decimal(\"3\")) == 0",
                "NUM IS GREATER THAN CNT|num.value().compareTo(cnt.value()) > 0",
                "NUM IS LESS THAN 5|num.value().compareTo(CobolMath.decimal(\"5\")) < 0",
                "NUM = ZERO|num.value().compareTo(CobolMath.ZERO) == 0",
                "NUM + 1 > CNT * 2|num.value().add(CobolMath.decimal(\"1\")).compareTo("
                        + "cnt.value().multiply(CobolMath.decimal(\"2\"))) > 0",
        })
        void numericRelationals(String condition, String expected) {
            assertThat(ifBody(condition)).contains("if (" + expected + ") {");
        }

        static Stream<Arguments> alphanumericConditions() {
            return Stream.of(
                    Arguments.of("TXT = 'ABC'", "CobolAlphanumeric.compare(txt.value(), \"ABC\") == 0"),
                    Arguments.of("'ABC' = TXT", "CobolAlphanumeric.compare(\"ABC\", txt.value()) == 0"),
                    Arguments.of("TXT > ALPHA", "CobolAlphanumeric.compare(txt.value(), alpha.value()) > 0"),
                    Arguments.of("TXT NOT = SPACES", "CobolAlphanumeric.compare(txt.value(), \" \") != 0"),
                    Arguments.of("SPACES = TXT", "CobolAlphanumeric.compare(\" \", txt.value()) == 0"),
                    Arguments.of("TXT = ZERO", "CobolAlphanumeric.compare(txt.value(), \"00000\") == 0"),
                    Arguments.of("ZERO = ALPHA", "CobolAlphanumeric.compare(\"000\", alpha.value()) == 0"),
                    Arguments.of("'AB' = ZERO", "CobolAlphanumeric.compare(\"AB\", \"00\") == 0"),
                    Arguments.of("ZERO = SPACES", "CobolAlphanumeric.compare(\"0\", \" \") == 0"));
        }

        @ParameterizedTest(name = "[{index}] IF {0}")
        @MethodSource("alphanumericConditions")
        void alphanumericRelationals(String condition, String expected) {
            assertThat(ifBody(condition)).contains("if (" + expected + ") {");
        }
        @ParameterizedTest(name = "[{index}] IF NUM IS {0}")
        @CsvSource(delimiter = '|', value = {
                "POSITIVE|num.value().signum() > 0",
                "NEGATIVE|num.value().signum() < 0",
                "ZERO|num.value().signum() == 0",
                "NOT POSITIVE|num.value().signum() <= 0",
                "NOT NEGATIVE|num.value().signum() >= 0",
                "NOT ZERO|num.value().signum() != 0",
        })
        void signConditions(String sign, String expected) {
            assertThat(ifBody("NUM IS " + sign)).contains("if (" + expected + ") {");
        }

        static Stream<Arguments> connectives() {
            String n1 = "num.value().compareTo(CobolMath.decimal(\"1\")) == 0";
            String c2 = "cnt.value().compareTo(CobolMath.decimal(\"2\")) == 0";
            String s3 = "snum.value().compareTo(CobolMath.decimal(\"3\")) == 0";
            return Stream.of(
                    Arguments.of("NUM = 1 AND CNT = 2 OR SNUM = 3", n1 + " && " + c2 + " || " + s3),
                    Arguments.of("NUM = 1 AND (CNT = 2 OR SNUM = 3)", n1 + " && (" + c2 + " || " + s3 + ")"),
                    Arguments.of("NOT NUM = 1", "!(" + n1 + ")"),
                    Arguments.of("NOT (NUM = 1 OR CNT = 2)", "!(" + n1 + " || " + c2 + ")"),
                    Arguments.of("NOT NUM = 1 AND CNT = 2", "!(" + n1 + ") && " + c2),
                    Arguments.of("NUM = 1 OR CNT = 2 AND SNUM = 3", n1 + " || " + c2 + " && " + s3),
                    Arguments.of("(NUM = 1 OR CNT = 2) AND SNUM = 3", "(" + n1 + " || " + c2 + ") && " + s3));
        }

        @ParameterizedTest(name = "[{index}] IF {0}")
        @MethodSource("connectives")
        void connectivesKeepTheAstGrouping(String condition, String expected) {
            assertThat(ifBody(condition)).contains("if (" + expected + ") {");
        }
        @Test
        void elseBlockAppearsOnlyWhenTheElseBranchIsNotEmpty() {
            String withElse = java("P1.", "  IF NUM = 1 DISPLAY 'A' ELSE DISPLAY 'B' END-IF.");
            assertThat(withElse).contains("} else {");
            assertThat(java("P1.", "  IF NUM = 1 DISPLAY 'A' END-IF.")).doesNotContain("else");
        }

        @Test
        void anEmptyThenBranchGivesAnIfWithAnEmptyBlock() {
            String java = java("P1.", "  IF NUM = 1 CONTINUE ELSE DISPLAY 'B' END-IF.");
            assertThat(java).contains("// L15: IF NUM = 1", "// L15: CONTINUE", "} else {");
        }

        @Test
        void nestedIfsNestTheirBlocks() {
            String java = java("P1.", "  IF NUM = 1", "    IF CNT = 2 DISPLAY 'X' END-IF", "  END-IF.");
            assertThat(java).contains("            if (cnt.value()");
        }

        @Test
        void aDivisionByANonZeroLiteralInAConditionIsFine() {
            assertThat(ifBody("NUM / 2 > 1")).contains("CobolMath.divide(num.value(), CobolMath.decimal(\"2\"))");
        }
    }

    // ====================================================================== PERFORM (12)

    @Nested
    class Performs {

        @Test
        void outOfLineOnceIsACall() {
            assertThat(java("P1.", "  PERFORM P2.", "P2.", "  CONTINUE.")).contains("        p2();\n");
        }

        @Test
        void timesWithALiteralCountIsAForLoopWithTheCountFixed() {
            assertThat(java("P1.", "  PERFORM P2 3 TIMES.", "P2.", "  CONTINUE."))
                    .contains("for (int j = 0; j < 3; j++) {\n            p2();\n        }");
            assertThat(java("P1.", "  PERFORM P2 0 TIMES.", "P2.", "  CONTINUE.")).contains("j < 0;");
        }

        @Test
        void timesWithAnItemCountReadsItOnce() {
            assertThat(java("P1.", "  PERFORM P2 CNT TIMES.", "P2.", "  CONTINUE."))
                    .contains("for (long j = 0, jMax = CobolMath.timesCount(cnt.value()); j < jMax; j++) {");
        }

        @Test
        void countersNeverReuseAFieldName() {
            // The standard data has a field I, so the first counter is j.
            assertThat(java("P1.", "  PERFORM 2 TIMES", "    PERFORM 3 TIMES", "      CONTINUE", "    END-PERFORM",
                    "  END-PERFORM."))
                    .contains("for (int j = 0; j < 2; j++) {", "for (int k = 0; k < 3; k++) {")
                    .doesNotContain("int i =");
        }

        @Test
        void untilTestsBeforeEachPass() {
            assertThat(java("P1.", "  PERFORM P2 UNTIL NUM > 10.", "P2.", "  ADD 1 TO NUM."))
                    .contains("while (!(num.value().compareTo(CobolMath.decimal(\"10\")) > 0)) {\n            p2();");
        }

        @Test
        void varyingStoresFromThenStepsWithTheCurrentByValue() {
            String java = java("P1.", "  PERFORM P2 VARYING CNT FROM 1 BY NUM UNTIL CNT > 10.", "P2.", "  CONTINUE.");
            assertThat(java).contains(
                    "        cnt.store(CobolMath.decimal(\"1\"));\n"
                            + "        while (!(cnt.value().compareTo(CobolMath.decimal(\"10\")) > 0)) {\n"
                            + "            p2();\n"
                            + "            cnt.store(cnt.value().add(num.value()));\n"
                            + "        }");
        }

        @Test
        void inlineFormsCarryTheirBodies() {
            String java = java("P1.",
                    "  PERFORM UNTIL NUM > 2", "    ADD 1 TO NUM", "  END-PERFORM",
                    "  PERFORM VARYING CNT FROM 1 BY 1 UNTIL CNT > 3", "    DISPLAY CNT", "  END-PERFORM",
                    "  PERFORM 2 TIMES", "    DISPLAY 'X'", "  END-PERFORM.");
            assertThat(java).contains("// L16: ADD 1 TO NUM", "CobolIO.display(cnt);", "CobolIO.display(\"X\");");
            assertThat(java).contains("while (!(num.value()", "while (!(cnt.value()", "for (int j = 0; j < 2; j++) {");
        }

        @Test
        void aCounterIsReleasedAfterItsLoop() {
            String java = java("P1.", "  PERFORM 2 TIMES", "    CONTINUE", "  END-PERFORM",
                    "  PERFORM 3 TIMES", "    CONTINUE", "  END-PERFORM.");
            assertThat(java).contains("for (int j = 0; j < 2; j++)", "for (int j = 0; j < 3; j++)");
        }
    }

    // ====================================================================== STOP RUN, GOBACK, CONTINUE (13)

    @Nested
    class Termination {

        @Test
        void stopRunAndGobackRaiseStopRun() {
            String java = java("P1.", "  DISPLAY 'A'", "  STOP RUN", "  DISPLAY 'B'.", "P2.", "  GOBACK.");
            assertThat(java.split("StopRun\\.raise\\(\\);", -1)).hasSize(3);
        }

        @Test
        void statementsAfterStopRunAreStillTranslatedAndCompile() {
            String java = java("P1.", "  STOP RUN", "  DISPLAY 'AFTER'.");
            assertThat(java).contains("StopRun.raise();\n        // L16: DISPLAY 'AFTER'\n        CobolIO.display(\"AFTER\");");
            assertCompiles("P1.", "  STOP RUN", "  DISPLAY 'AFTER'.");
        }

        @Test
        void continueWritesOnlyItsComment() {
            String java = java("P1.", "  CONTINUE.");
            assertThat(java).contains("    private void p1() {\n        // L15: CONTINUE\n    }\n");
        }
    }

    // ====================================================================== large methods (15.4, 16.5)

    @Nested
    class Splitting {

        private final List<String> data = List.of("77 BIG PIC 9(5) VALUE 0.", "77 OTHER PIC 9(5) VALUE 0.");

        private String[] manyAdds(int count, String indent) {
            List<String> lines = new ArrayList<>();
            for (int k = 0; k < count; k++) {
                lines.add(indent + "ADD 1 TO BIG");
            }
            return lines.toArray(String[]::new);
        }

        private String[] concat(String[]... parts) {
            List<String> all = new ArrayList<>();
            for (String[] part : parts) {
                all.addAll(List.of(part));
            }
            return all.toArray(String[]::new);
        }

        @Test
        void aHugeParagraphIsSplitIntoHelpersCalledInOrder() {
            String java = TranslatorTestSupport.unwrapped(Seance.translate(source(data,
                    concat(new String[] {"P1."}, manyAdds(5000, "  "), new String[] {"  DISPLAY BIG."}))).javaSource());
            assertThat(java).contains("p1Part2();", "p1Part3();", "private void p1Part2() {");
            assertThat(java.indexOf("p1Part2();")).isLessThan(java.indexOf("p1Part3();"));
            assertThat(java.indexOf("p1Part3();")).isLessThan(java.indexOf("CobolIO.display(big);"));
            assertThat(java.indexOf("private void p1()")).isLessThan(java.indexOf("private void p1Part2()"));
        }

        @Test
        void aSplitProgramBehavesLikeTheUnsplitOne() {
            String out = TranslatorTestSupport.run(data, "",
                    concat(new String[] {"P1."}, manyAdds(3000, "  "), new String[] {"  DISPLAY BIG."}));
            assertThat(out).isEqualTo("03000\n");
        }

        @Test
        void aSplitProgramStillCompilesUnderTheJvmLimit() {
            TranslationResult r = Seance.translate(source(data,
                    concat(new String[] {"P1."}, manyAdds(8000, "  "), new String[] {"  STOP RUN."})));
            RunHarness.compile(r).close();
        }

        @Test
        void stopRunInALaterChunkStillEndsTheProgram() {
            String out = TranslatorTestSupport.run(data, "",
                    concat(new String[] {"P1."}, manyAdds(3000, "  "),
                            new String[] {"  DISPLAY 'BEFORE'", "  STOP RUN", "  DISPLAY 'AFTER'."}));
            assertThat(out).isEqualTo("BEFORE\n");
        }

        @Test
        void anIfBranchTooLargeForOneMethodIsSplitToo() {
            String[] body = concat(new String[] {"P1.", "  IF OTHER = 0"}, manyAdds(3000, "    "),
                    new String[] {"  END-IF", "  DISPLAY BIG."});
            String java = TranslatorTestSupport.unwrapped(Seance.translate(source(data, body)).javaSource());
            assertThat(java).contains("private void p1Part2() {");
            assertThat(TranslatorTestSupport.run(data, "", body)).isEqualTo("03000\n");
        }

        @Test
        void anInlinePerformBodyTooLargeForOneMethodIsSplitToo() {
            String[] body = concat(new String[] {"P1.", "  PERFORM 2 TIMES"}, manyAdds(1700, "    "),
                    new String[] {"  END-PERFORM", "  DISPLAY BIG."});
            assertThat(TranslatorTestSupport.run(data, "", body)).isEqualTo("03400\n");
        }

        @Test
        void leadingStatementsAreSplitLikeParagraphs() {
            String[] lines = manyAdds(3000, "");
            lines[lines.length - 1] = lines[lines.length - 1] + ".";
            String java = TranslatorTestSupport.unwrapped(Seance.translate(source(data, lines)).javaSource());
            assertThat(java).contains("private void procedureStartPart2() {");
        }

        @Test
        void smallProgramsAreNotSplit() {
            assertThat(java("P1.", "  CONTINUE.")).doesNotContain("Part2");
        }

        @Test
        void oneStatementTooLargeForAMethodIsAnError() {
            List<String> lines = new ArrayList<>(List.of("P1.", "  DISPLAY"));
            for (int k = 0; k < 800; k++) {
                lines.add("    'X' 'X' 'X' 'X' 'X' 'X' 'X' 'X' 'X' 'X' 'X' 'X' 'X'");
            }
            lines.set(lines.size() - 1, lines.get(lines.size() - 1) + ".");
            assertThatThrownBy(() -> Seance.translate(source(lines.toArray(String[]::new))))
                    .isInstanceOf(TranslationException.class)
                    .hasMessageContaining("Statement too large to translate")
                    .satisfies(e -> {
                        assertThat(((TranslationException) e).line()).isEqualTo(15);
                        assertThat(((TranslationException) e).column()).isEqualTo(10);
                    });
        }
    }
    // ====================================================================== names

    @Test
    void fieldAndMethodNamesComeFromTheNameMapper() {
        TranslationResult r = translate("MAIN.", "  DISPLAY 'X'.");
        assertThat(r.javaSource()).contains("private void main_2() {");
        assertThat(r.nameMap()).containsEntry("MAIN", "main_2").containsEntry("NUM", "num");
        assertThat(r.warnings()).anyMatch(w -> w.contains("MAIN") && w.contains("main_2"));
        assertThat(r.className()).isEqualTo("Demo");
    }
}
