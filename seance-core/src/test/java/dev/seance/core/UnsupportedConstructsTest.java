package dev.seance.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import dev.seance.core.ast.Program;
import dev.seance.core.parser.FrontEnd;
import dev.seance.core.semantic.Validator;

/**
 * Req 16.1, 16.5, 19.5, 22.3: one minimal program per Unsupported_Construct, each rejected with an
 * UnsupportedFeatureException that names the construct and points at its first token.
 */
class UnsupportedConstructsTest {

    /** Lines 1-8 are fixed; the line under test is line {@value #TEST_LINE} (data) or later. */
    private static final List<String> HEADER = List.of(
            "IDENTIFICATION DIVISION.",   // 1
            "PROGRAM-ID. T.",             // 2
            "DATA DIVISION.",             // 3
            "WORKING-STORAGE SECTION.",   // 4
            "01 N PIC 9(3).",             // 5
            "01 X PIC X(3).",             // 6
            "01 G.",                      // 7
            "   05 GC PIC 9.");           // 8
    private static final int TEST_LINE = 9;
    /** Procedure statements start on this line in {@link #proc}. */
    private static final int PROC_LINE = 10;

    private record Case(String name, String source, int line, int column, String messagePart) {
        @Override
        public String toString() {
            return name;
        }
    }

    private static String join(List<String> codeLines) {
        StringBuilder sb = new StringBuilder();
        for (String l : codeLines) {
            sb.append("       ").append(l).append('\n');
        }
        return sb.toString();
    }

    /** A data entry on line 9, then an empty procedure division. */
    private static Case data(String name, String entry, String marker, String messagePart) {
        List<String> lines = new ArrayList<>(HEADER);
        lines.add(entry);
        lines.add("PROCEDURE DIVISION.");
        return new Case(name, join(lines), TEST_LINE, 8 + entry.indexOf(marker), messagePart);
    }

    /** Statements on lines 10 and following (the construct is on line 10 + lineOffset). */
    private static Case proc(String name, String marker, String messagePart, int lineOffset, String... statements) {
        List<String> lines = new ArrayList<>(HEADER);
        lines.add("PROCEDURE DIVISION.");
        lines.addAll(List.of(statements));
        String target = statements[lineOffset];
        return new Case(name, join(lines), PROC_LINE + lineOffset, 8 + target.indexOf(marker), messagePart);
    }

    private static Case proc(String name, String statement, String marker, String messagePart) {
        return proc(name, marker, messagePart, 0, statement);
    }

    static Stream<Arguments> cases() {
        List<Case> cases = new ArrayList<>(List.of(
                // source format and lexical
                new Case("continuation line", join(HEADER) + "      -    'MORE'\n", TEST_LINE, 7, "Continuation"),
                data("numeric literal over 18 digits", "01 B PIC 9 VALUE 1234567890123456789.", "1234", "18 digits"),
                // PIC
                data("edited PIC", "01 B PIC ZZ9.", "ZZ9", "'Z'"),
                data("edited PIC currency", "01 B PIC $$9.", "$$9", "'$'"),
                data("misplaced S", "01 B PIC 9S.", "9S", "'S'"),
                data("second V", "01 B PIC 9V9V9.", "9V9V9", "'V'"),
                data("X mixed with 9", "01 B PIC X9.", "X9", "mixing 'X'"),
                data("PIC over 18 digits", "01 B PIC 9(19).", "9(19)", "18"),
                // divisions and sections
                new Case("INPUT-OUTPUT SECTION", join(List.of("IDENTIFICATION DIVISION.", "PROGRAM-ID. T.",
                        "ENVIRONMENT DIVISION.", "INPUT-OUTPUT SECTION.")), 4, 8, "INPUT-OUTPUT SECTION"),
                new Case("FILE SECTION", join(List.of("IDENTIFICATION DIVISION.", "PROGRAM-ID. T.", "DATA DIVISION.",
                        "FILE SECTION.")), 4, 8, "FILE SECTION"),
                data("LINKAGE SECTION", "LINKAGE SECTION.", "LINKAGE", "LINKAGE SECTION"),
                // data entries
                data("level 66", "66 R RENAMES N.", "66", "Level 66"),
                data("level 88", "88 OK VALUE 1.", "88", "Level 88"),
                data("OCCURS", "01 T PIC 9 OCCURS 3.", "OCCURS", "OCCURS"),
                data("REDEFINES", "01 T REDEFINES N PIC 9(3).", "REDEFINES", "REDEFINES"),
                data("COMP", "01 T PIC 9 COMP.", "COMP", "COMP"),
                data("COMP-3", "01 T PIC 9 COMP-3.", "COMP-3", "COMP-3"),
                data("BINARY", "01 T PIC 9 USAGE BINARY.", "BINARY", "BINARY"),
                data("FILLER", "01 FILLER PIC X.", "FILLER", "FILLER"),
                data("VALUE on group", "01 H VALUE SPACES. 05 HC PIC X.", "VALUE", "VALUE on a group"),
                data("level 77 as a group", "77 H. 05 HC PIC X.", "05", "Level 77"),
                data("figurative ALL", "01 T PIC X VALUE ALL '*'.", "ALL", "ALL"),
                data("COPY", "COPY MEMBERS.", "COPY", "COPY"),
                // procedure division structure
                proc("SECTION", "MAIN SECTION.", "MAIN", "SECTION"),
                new Case("PROCEDURE DIVISION USING", join(List.of("IDENTIFICATION DIVISION.", "PROGRAM-ID. T.",
                        "PROCEDURE DIVISION USING N.")), 3, 27, "USING"),
                new Case("PROCEDURE DIVISION RETURNING", join(List.of("IDENTIFICATION DIVISION.", "PROGRAM-ID. T.",
                        "PROCEDURE DIVISION RETURNING N.")), 3, 27, "RETURNING"),
                // statements and phrases
                proc("ON SIZE ERROR", "ADD 1 TO N ON SIZE ERROR CONTINUE.", "ON", "ON SIZE ERROR"),
                proc("NOT ON SIZE ERROR", "ADD 1 TO N NOT ON SIZE ERROR CONTINUE.", "NOT", "NOT ON SIZE ERROR"),
                proc("REMAINDER", "DIVIDE 2 INTO N GIVING N REMAINDER N.", "REMAINDER", "REMAINDER"),
                proc("FUNCTION", "COMPUTE N = FUNCTION ABS(N).", "FUNCTION", "FUNCTION"),
                proc("abbreviated combined condition", "IF N = 1 OR 2 CONTINUE END-IF.", "2 ", "Abbreviated"),
                proc("PERFORM THRU", "PERFORM P1 THRU P2.", "THRU", "THRU"),
                proc("PERFORM THROUGH", "PERFORM P1 THROUGH P2.", "THROUGH", "THROUGH"),
                proc("WITH TEST AFTER", "PERFORM P1 WITH TEST AFTER UNTIL N > 1.", "WITH", "TEST AFTER"),
                proc("VARYING AFTER", "PERFORM P1 VARYING N FROM 1 BY 1 UNTIL N > 2 AFTER N", "AFTER", "AFTER"),
                proc("ACCEPT FROM", "ACCEPT N FROM DATE.", "FROM", "ACCEPT FROM"),
                proc("DISPLAY UPON", "DISPLAY N UPON CONSOLE.", "UPON", "DISPLAY UPON"),
                proc("NEXT SENTENCE", "IF N = 1 NEXT SENTENCE END-IF.", "NEXT", "NEXT SENTENCE"),
                proc("MOVE CORRESPONDING", "MOVE CORRESPONDING G TO G.", "CORRESPONDING", "CORRESPONDING"),
                proc("qualified name", "MOVE GC OF G TO N.", "OF", "Qualified"),
                proc("subscript", "DISPLAY N(1).", "(", "Subscripts"),
                // validator
                proc("group item misuse", "MOVE G TO N.", "G ", "Group item G"),
                proc("recursive PERFORM", "PERFORM P1.", "Recursive PERFORM", 2, "STOP RUN.", "P1.", "PERFORM P1."),
                proc("non-integer exponent", "COMPUTE N = 2 ** 0.5.", "0.5", "exponent"),
                proc("alphanumeric-to-numeric MOVE", "MOVE X TO N.", "MOVE", "Alphanumeric-to-numeric MOVE"),
                proc("signed numeric-to-alphanumeric MOVE", "MOVE -1 TO X.", "MOVE", "Numeric-to-alphanumeric MOVE"),
                proc("alphanumeric vs numeric comparison", "IF X = N CONTINUE END-IF.", "X =", "Comparing"),
                proc("sign test on alphanumeric", "IF X IS POSITIVE CONTINUE END-IF.", "X IS", "sign condition")));
        for (String verb : List.of("EVALUATE", "GO", "ALTER", "STRING", "UNSTRING", "INSPECT", "CALL", "COPY", "OPEN",
                "CLOSE", "READ", "WRITE", "REWRITE", "DELETE", "START", "SEARCH", "SET", "INITIALIZE", "EXIT")) {
            cases.add(proc(verb + " statement", verb, verb, 1, "DISPLAY N", "   " + verb + " SOMETHING."));
        }
        return cases.stream().map(Arguments::of);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void isRejectedAsUnsupported(Case c) {
        Throwable t = catchThrowable(() -> {
            Program p = new FrontEnd().parse(c.source());
            new Validator().validate(p);
        });
        assertThat(t).as(c.name()).isExactlyInstanceOf(UnsupportedFeatureException.class);
        UnsupportedFeatureException e = (UnsupportedFeatureException) t;
        assertThat(e.getMessage()).as(c.name()).contains(c.messagePart());
        assertThat(e.line()).as(c.name() + ": " + e.getMessage()).isEqualTo(c.line());
        assertThat(e.column()).as(c.name() + ": " + e.getMessage()).isEqualTo(c.column());
    }
}
