package dev.seance.core.parser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import dev.seance.core.SeanceException;
import dev.seance.core.ast.Identifier;
import dev.seance.core.ast.NumberLiteral;
import dev.seance.core.ast.Program;
import dev.seance.core.ast.Statement;

/** Builds fixed-format test sources. Code lines start at column 8. */
final class ParserTestSupport {

    private ParserTestSupport() {
    }

    static final String PREFIX = "       "; // columns 1-6 + blank indicator

    /** Joins code lines into fixed-format source; line i (1-based) is codeLines[i-1]. */
    static String src(String... codeLines) {
        StringBuilder sb = new StringBuilder();
        for (String l : codeLines) {
            sb.append(PREFIX).append(l).append('\n');
        }
        return sb.toString();
    }

    /** Lines 1-3 are the headers; procedure lines start at line {@value #PROC_FIRST_LINE}. */
    static final int PROC_FIRST_LINE = 4;

    static String proc(String... procLines) {
        List<String> lines = new ArrayList<>(List.of(
                "IDENTIFICATION DIVISION.",
                "PROGRAM-ID. T.",
                "PROCEDURE DIVISION."));
        lines.addAll(List.of(procLines));
        return src(lines.toArray(String[]::new));
    }

    /** Lines 1-4 are headers, data lines start at line {@value #DATA_FIRST_LINE}. */
    static final int DATA_FIRST_LINE = 5;

    static String data(String... dataLines) {
        List<String> lines = new ArrayList<>(List.of(
                "IDENTIFICATION DIVISION.",
                "PROGRAM-ID. T.",
                "DATA DIVISION.",
                "WORKING-STORAGE SECTION."));
        lines.addAll(List.of(dataLines));
        lines.add("PROCEDURE DIVISION.");
        lines.add("STOP RUN.");
        return src(lines.toArray(String[]::new));
    }

    static Program parse(String source) {
        return new FrontEnd().parse(source);
    }

    static List<Statement> statements(String... procLines) {
        return parse(proc(procLines)).leadingStatements();
    }

    static Statement single(String... procLines) {
        List<Statement> s = statements(procLines);
        assertThat(s).hasSize(1);
        return s.get(0);
    }

    static SeanceException error(String source) {
        Throwable t = catchThrowable(() -> parse(source));
        assertThat(t).as("expected an error").isInstanceOf(SeanceException.class);
        return (SeanceException) t;
    }

    static <T extends SeanceException> T error(String source, Class<T> type, int line, int column) {
        SeanceException e = error(source);
        assertThat(e).isExactlyInstanceOf(type);
        assertThat(e.line()).as("line of: " + e.getMessage()).isEqualTo(line);
        assertThat(e.column()).as("column of: " + e.getMessage()).isEqualTo(column);
        assertThat(e.getMessage()).isNotBlank();
        return type.cast(e);
    }

    static Identifier id(String name) {
        return new Identifier(name);
    }

    static NumberLiteral num(String v) {
        return new NumberLiteral(new BigDecimal(v));
    }
}
