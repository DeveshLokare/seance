package dev.seance.core.semantic;

import static dev.seance.core.semantic.SemanticTestSupport.DATA_FIRST_LINE;
import static dev.seance.core.semantic.SemanticTestSupport.parse;
import static dev.seance.core.semantic.SemanticTestSupport.source;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.seance.core.ParseException;
import dev.seance.core.ast.NumericPic;
import dev.seance.core.ast.Program;

class SymbolTableTest {

    private static final int D = DATA_FIRST_LINE;

    @Test
    void indexesNestedItemsAndParagraphs() {
        Program p = parse(source(List.of("01 G.", "   05 H.", "      10 LEAF PIC 9.", "77 TOP PIC 99."),
                "P1.", "STOP RUN.", "P2.", "CONTINUE."));
        SymbolTable table = new SymbolTable(p);
        assertThat(table.dataItem("G")).get().satisfies(g -> assertThat(g.isGroup()).isTrue());
        assertThat(table.dataItem("H")).isPresent();
        assertThat(table.dataItem("LEAF")).get().satisfies(l -> assertThat(l.pic()).contains(new NumericPic(1, 0, false)));
        assertThat(table.dataItem("TOP")).isPresent();
        assertThat(table.dataItem("P1")).isEmpty();
        assertThat(table.isParagraph("P1")).isTrue();
        assertThat(table.isParagraph("P2")).isTrue();
        assertThat(table.paragraph("P2")).isPresent();
        assertThat(table.isParagraph("LEAF")).isFalse();
        assertThat(table.dataItem("MISSING")).isEmpty();
    }

    @Test
    void duplicateDataNamesAreReportedAtTheSecondDeclaration() {
        Program p = parse(source(List.of("01 G.", "   05 DUP PIC 9.", "   05 OTHER PIC 9.", "77 DUP PIC 9."), "STOP RUN."));
        ParseException e = catchThrowableOfType(ParseException.class, () -> new SymbolTable(p));
        assertThat(e.getMessage()).contains("DUP");
        assertThat(e.line()).isEqualTo(D + 3);
        assertThat(e.column()).isEqualTo(11);
    }

    @Test
    void duplicateNestedDataNames() {
        Program p = parse(source(List.of("01 A.", "   05 X PIC 9.", "01 B.", "   05 X PIC 9."), "STOP RUN."));
        ParseException e = catchThrowableOfType(ParseException.class, () -> new SymbolTable(p));
        assertThat(e.line()).isEqualTo(D + 3);
        assertThat(e.column()).isEqualTo(14);
    }

    @Test
    void duplicateParagraphNames() {
        Program p = parse(source(List.of("77 N PIC 9."), "P1.", "CONTINUE.", "  P1.", "STOP RUN."));
        ParseException e = catchThrowableOfType(ParseException.class, () -> new SymbolTable(p));
        assertThat(e.getMessage()).contains("P1");
        assertThat(e.line()).isEqualTo(D + 1 + 1 + 2);
        assertThat(e.column()).isEqualTo(10);
    }

    @Test
    void paragraphNamedLikeADataItem() {
        Program p = parse(source(List.of("77 SAME PIC 9."), "SAME.", "STOP RUN."));
        ParseException e = catchThrowableOfType(ParseException.class, () -> new SymbolTable(p));
        assertThat(e.getMessage()).contains("SAME");
        assertThat(e.line()).isEqualTo(D + 2);
        assertThat(e.column()).isEqualTo(8);
    }
}
