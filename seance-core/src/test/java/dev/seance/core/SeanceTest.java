package dev.seance.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.seance.core.ast.Display;
import dev.seance.core.ast.Identifier;
import dev.seance.core.ast.Paragraph;
import dev.seance.core.ast.Program;
import dev.seance.core.ast.Statement;

class SeanceTest {

    private static String source(String... procedure) {
        StringBuilder sb = new StringBuilder();
        for (String line : List.of("IDENTIFICATION DIVISION.", "PROGRAM-ID. DEMO.", "DATA DIVISION.",
                "WORKING-STORAGE SECTION.", "77 NUM PIC 99.", "77 STATIC PIC 99.", "PROCEDURE DIVISION.")) {
            sb.append("       ").append(line).append('\n');
        }
        for (String line : procedure) {
            sb.append("       ").append(line).append('\n');
        }
        return sb.toString();
    }

    @Test
    void translatesAProgramIntoAResult() {
        TranslationResult r = Seance.translate(source("MAIN-PARA.", "  MOVE 5 TO NUM", "  STOP RUN."));
        assertThat(r.className()).isEqualTo("Demo");
        assertThat(r.javaSource()).contains("public final class Demo");
        assertThat(r.nameMap()).containsExactly(
                java.util.Map.entry("NUM", "num"), java.util.Map.entry("STATIC", "static_"),
                java.util.Map.entry("MAIN-PARA", "mainPara"));
        assertThat(r.warnings()).containsExactly("Data item STATIC is named static_ in Java (static is a Java keyword)");
    }

    @Test
    void theResultIsImmutable() {
        TranslationResult r = Seance.translate(source("MAIN-PARA.", "  STOP RUN."));
        org.junit.jupiter.api.Assertions.assertThrows(UnsupportedOperationException.class,
                () -> r.nameMap().put("X", "x"));
        org.junit.jupiter.api.Assertions.assertThrows(UnsupportedOperationException.class,
                () -> r.warnings().add("x"));
    }

    @Test
    void aParseErrorKeepsItsPosition() {
        Throwable t = catchThrowable(() -> Seance.translate(source("MAIN-PARA.", "  FROBNICATE NUM.")));
        assertThat(t).isExactlyInstanceOf(ParseException.class);
        assertThat(((SeanceException) t).line()).isEqualTo(9);
    }

    @Test
    void anUnsupportedConstructKeepsItsPosition() {
        Throwable t = catchThrowable(() -> Seance.translate(source("MAIN-PARA.", "  EVALUATE NUM", "  END-EVALUATE.")));
        assertThat(t).isExactlyInstanceOf(UnsupportedFeatureException.class);
        assertThat(((SeanceException) t).line()).isEqualTo(9);
        assertThat(t.getMessage()).contains("EVALUATE");
    }

    @Test
    void aValidatorErrorKeepsItsPosition() {
        Throwable t = catchThrowable(() -> Seance.translate(source("MAIN-PARA.", "  MOVE NOPE TO NUM.")));
        assertThat(t).isExactlyInstanceOf(ParseException.class);
        assertThat(((SeanceException) t).line()).isEqualTo(9);
    }

    @Test
    void anInternalErrorBecomesATranslationExceptionAtTheCurrentStatement() {
        // After validation the AST is changed so that the second statement names a field that does not exist.
        Throwable t = catchThrowable(() -> Seance.translate(source("MAIN-PARA.", "  DISPLAY 'A'", "  DISPLAY NUM."),
                program -> corrupt(program)));
        assertThat(t).isExactlyInstanceOf(TranslationException.class);
        TranslationException e = (TranslationException) t;
        assertThat(e.line()).isEqualTo(10);
        assertThat(e.column()).isEqualTo(10);
        assertThat(e.getCause()).isNotNull();
        assertThat(e.getMessage()).contains("Internal error");
    }

    private static Program corrupt(Program program) {
        Paragraph p = program.paragraphs().get(0);
        List<Statement> statements = new ArrayList<>(p.statements());
        Display last = (Display) statements.get(1);
        statements.set(1, new Display(List.of(new Identifier("NO-SUCH-FIELD")), last.noAdvancing(), last.line(),
                last.column(), last.statementText()));
        List<Paragraph> paragraphs = List.of(new Paragraph(p.name(), statements, p.line(), p.column()));
        return new Program(program.programId(), program.workingStorage(), program.leadingStatements(), paragraphs,
                program.line());
    }

    @Test
    void anInternalErrorOutsideAnyStatementReportsLineOneColumnOne() {
        // A null data item makes the NameMapper fail before the emitter reaches any statement.
        Throwable t = catchThrowable(() -> Seance.translate(source("MAIN-PARA.", "  STOP RUN."),
                program -> new Program("DEMO", java.util.Arrays.asList((dev.seance.core.ast.DataItem) null), List.of(),
                        List.of(), program.line())));
        assertThat(t).isExactlyInstanceOf(TranslationException.class);
        assertThat(((TranslationException) t).line()).isEqualTo(1);
        assertThat(((TranslationException) t).column()).isEqualTo(1);
        assertThat(t.getCause()).isInstanceOf(NullPointerException.class);
    }
    @Test
    void translationIsDeterministic() {
        String src = source("MAIN-PARA.", "  ADD 1 TO NUM", "  DISPLAY NUM.");
        TranslationResult one = Seance.translate(src);
        TranslationResult two = Seance.translate(src);
        assertThat(one).isEqualTo(two);
        assertThat(one.javaSource()).isEqualTo(two.javaSource());
    }
}
