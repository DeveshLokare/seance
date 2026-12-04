package dev.seance.core.semantic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.util.ArrayList;
import java.util.List;

import dev.seance.core.SeanceException;
import dev.seance.core.ast.Program;
import dev.seance.core.parser.FrontEnd;

/** Builds a program with data lines from line 5 and procedure lines after "PROCEDURE DIVISION.". */
final class SemanticTestSupport {

    private SemanticTestSupport() {
    }

    static final int DATA_FIRST_LINE = 5;

    /** The standard data division used by most validator tests. */
    static final List<String> STANDARD_DATA = List.of(
            "01 GRP.",                       // 5
            "   05 NUM PIC 9(3).",           // 6
            "   05 SNUM PIC S9(3).",         // 7
            "   05 DEC PIC 9(3)V99.",        // 8
            "   05 TXT PIC X(5).",           // 9
            "77 CNT PIC 99.",                // 10
            "77 ALPHA PIC X(3).");           // 11

    /** First procedure line when {@link #STANDARD_DATA} is used. */
    static final int P = DATA_FIRST_LINE + STANDARD_DATA.size() + 1;

    static String source(List<String> data, String... proc) {
        List<String> lines = new ArrayList<>(List.of(
                "IDENTIFICATION DIVISION.", "PROGRAM-ID. T.", "DATA DIVISION.", "WORKING-STORAGE SECTION."));
        lines.addAll(data);
        lines.add("PROCEDURE DIVISION.");
        lines.addAll(List.of(proc));
        StringBuilder sb = new StringBuilder();
        for (String l : lines) {
            sb.append("       ").append(l).append('\n');
        }
        return sb.toString();
    }

    static String source(String... proc) {
        return source(STANDARD_DATA, proc);
    }

    static Program parse(String source) {
        return new FrontEnd().parse(source);
    }

    static Program validate(String source) {
        Program p = parse(source);
        Program result = new Validator().validate(p);
        assertThat(result).isSameAs(p);
        return result;
    }

    static <T extends SeanceException> T error(String source, Class<T> type, int line, int column) {
        Program p = parse(source);
        Throwable t = catchThrowable(() -> new Validator().validate(p));
        assertThat(t).as("validation error").isExactlyInstanceOf(type);
        SeanceException e = (SeanceException) t;
        assertThat(e.line()).as("line of: " + e.getMessage()).isEqualTo(line);
        assertThat(e.column()).as("column of: " + e.getMessage()).isEqualTo(column);
        assertThat(e.getMessage()).isNotBlank();
        return type.cast(e);
    }
}
