package dev.seance.core.translate;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import dev.seance.core.ast.DataItem;
import dev.seance.core.ast.NumericPic;
import dev.seance.core.ast.Paragraph;
import dev.seance.core.ast.Program;

class NameMapperTest {

    static DataItem item(String name) {
        return new DataItem(77, name, Optional.of(new NumericPic(1, 0, false)), Optional.empty(), List.of());
    }

    static DataItem group(String name, DataItem... children) {
        return new DataItem(1, name, Optional.empty(), Optional.empty(), List.of(children));
    }

    static Paragraph paragraph(String name) {
        return new Paragraph(name, List.of());
    }

    static Program program(String id, List<DataItem> data, List<Paragraph> paragraphs) {
        return new Program(id, data, List.of(), paragraphs, 1);
    }

    static JavaNames map(String id, List<DataItem> data, List<String> paragraphs) {
        return new NameMapper().map(program(id, data, paragraphs.stream().map(NameMapperTest::paragraph).toList()));
    }

    // ------------------------------------------------------------------ base mapping (7.1 to 7.3)

    @ParameterizedTest
    @CsvSource({
            "WS-CUST-BAL,wsCustBal",
            "CALC-INTEREST,calcInterest",
            "A,a",
            "A-1,a1",
            "WS--X,wsX",
            "TOTAL,total",
            "X1-Y2,x1Y2",
            "1ST-ITEM,f1stItem",
    })
    void dataNamesAreLowerCamelCase(String cobol, String java) {
        JavaNames names = map("P", List.of(item(cobol)), List.of());
        assertThat(names.field(cobol)).isEqualTo(java);
    }

    @ParameterizedTest
    @CsvSource({
            "CALC-INTEREST,calcInterest",
            "100-MAIN,p100Main",
            "MAIN-PARA,mainPara",
            "9,p9",
    })
    void paragraphNamesAreLowerCamelCase(String cobol, String java) {
        assertThat(map("P", List.of(), List.of(cobol)).method(cobol)).isEqualTo(java);
    }

    @ParameterizedTest
    @CsvSource({
            "SIMPLE-INTEREST,SimpleInterest",
            "PAYROLL,Payroll",
            "7-UP,P7Up",
            "A,A",
    })
    void classNamesAreUpperCamelCase(String id, String java) {
        assertThat(map(id, List.of(), List.of()).className()).isEqualTo(java);
    }

    // ------------------------------------------------------------------ reserved names (7.4 to 7.6)

    @ParameterizedTest
    @CsvSource({"CLASS,class_", "INT,int_", "NEW,new_", "TRUE,true_", "NULL,null_", "VAR,var_", "RECORD,record_",
            "WHEN,when_", "FINAL,final_", "GOTO,goto_", "STATIC,static_"})
    void keywordsGetAnUnderscore(String cobol, String java) {
        JavaNames names = map("P", List.of(item(cobol)), List.of());
        assertThat(names.field(cobol)).isEqualTo(java);
        assertThat(names.warnings()).containsExactly(
                "Data item " + cobol + " is named " + java + " in Java (" + cobol.toLowerCase() + " is a Java keyword)");
    }

    @ParameterizedTest
    @CsvSource({"RUN,run_2", "MAIN,main_2", "TO-STRING,toString_2", "HASH-CODE,hashCode_2", "GET-CLASS,getClass_2",
            "PROCEDURE-START,procedureStart_2", "WAIT,wait_2", "CLONE,clone_2", "FINALIZE,finalize_2",
            "NOTIFY-ALL,notifyAll_2", "EQUALS,equals_2"})
    void generatedAndObjectMemberNamesAreOffLimits(String cobol, String java) {
        assertThat(map("P", List.of(item(cobol)), List.of()).field(cobol)).isEqualTo(java);
        JavaNames asParagraph = map("P", List.of(), List.of(cobol));
        assertThat(asParagraph.method(cobol)).isEqualTo(java);
        assertThat(asParagraph.warnings()).hasSize(1);
        assertThat(asParagraph.warnings().get(0)).startsWith("Paragraph " + cobol + " is named " + java);
    }

    @Test
    void procedureStartMethodNameIsAlwaysReserved() {
        assertThat(map("P", List.of(), List.of()).procedureStartMethod()).isEqualTo("procedureStart");
    }

    @ParameterizedTest
    @CsvSource({"STRING,StringProgram", "OBJECT,ObjectProgram", "COBOL-NUMERIC,CobolNumericProgram",
            "COBOL-ALPHANUMERIC,CobolAlphanumericProgram", "COBOL-I-O,CobolIOProgram", "COBOL-MATH,CobolMathProgram",
            "STOP-RUN,StopRunProgram", "SIZE-ERROR,SizeErrorProgram"})
    void classNamesThatMatchUsedTypesGetProgramAppended(String id, String java) {
        JavaNames names = map(id, List.of(), List.of());
        assertThat(names.className()).isEqualTo(java);
        assertThat(names.warnings()).hasSize(1);
        assertThat(names.warnings().get(0)).contains(id).contains(java);
    }

    // ------------------------------------------------------------------ collisions (7.7, 7.8)

    @Test
    void collidingNamesGetSuffixesInDeclarationOrder() {
        JavaNames names = map("P", List.of(item("A-1"), item("A1"), item("A--1")), List.of());
        assertThat(names.field("A-1")).isEqualTo("a1");
        assertThat(names.field("A1")).isEqualTo("a1_2");
        assertThat(names.field("A--1")).isEqualTo("a1_3");
        assertThat(names.warnings()).containsExactly(
                "Data item A1 is named a1_2 in Java (a1 is already used)",
                "Data item A--1 is named a1_3 in Java (a1 is already used)");
    }

    @Test
    void dataNamesComeBeforeParagraphsAndShareOneNamespace() {
        JavaNames names = map("P", List.of(item("WS-X")), List.of("WS--X", "WS-X-1"));
        assertThat(names.field("WS-X")).isEqualTo("wsX");
        assertThat(names.method("WS--X")).isEqualTo("wsX_2");
        assertThat(names.method("WS-X-1")).isEqualTo("wsX1");
    }

    @Test
    void aSuffixedNameCannotClashWithALaterRealName() {
        // A-1 and A1 map to a1 and a1_2; a third name that maps to a1_2 directly cannot exist, but a name
        // such as A1-2 maps to a12 and A-1-2 as well: the second becomes a12_2.
        JavaNames names = map("P", List.of(item("A1-2"), item("A-1-2")), List.of());
        assertThat(names.field("A1-2")).isEqualTo("a12");
        assertThat(names.field("A-1-2")).isEqualTo("a12_2");
    }

    @Test
    void keywordSuffixAndCollisionSuffixCombine() {
        JavaNames names = map("P", List.of(item("CLASS"), item("CLASS-")), List.of());
        assertThat(names.field("CLASS")).isEqualTo("class_");
        assertThat(names.field("CLASS-")).isEqualTo("class__2");
    }

    @Test
    void groupItemsGetNoNameButTheirChildrenDo() {
        JavaNames names = map("P", List.of(group("WS-GROUP", item("WS-A"), item("WS-B"))), List.of("MAIN-PARA"));
        assertThat(names.nameMap().keySet()).containsExactly("WS-A", "WS-B", "MAIN-PARA");
        assertThat(names.nameMap().values()).containsExactly("wsA", "wsB", "mainPara");
    }

    @Test
    void nameMapListsItemsInDeclarationOrderThenParagraphs() {
        JavaNames names = map("P", List.of(item("Z"), item("A")), List.of("Q", "B"));
        assertThat(names.nameMap().keySet()).containsExactly("Z", "A", "Q", "B");
    }

    @Test
    void mappingTheSameProgramTwiceGivesTheSameResult() {
        Program p = program("DEMO", List.of(item("CLASS"), item("A-1"), item("A1")),
                List.of(paragraph("RUN"), paragraph("A--1")));
        JavaNames one = new NameMapper().map(p);
        JavaNames two = new NameMapper().map(p);
        assertThat(one.nameMap()).isEqualTo(two.nameMap());
        assertThat(one.warnings()).isEqualTo(two.warnings());
        assertThat(one.className()).isEqualTo(two.className());
    }

    // ------------------------------------------------------------------ locals and helpers (7.10)

    @Test
    void localCountersSkipFieldAndMethodNames() {
        JavaNames names = map("P", List.of(item("I"), item("J"), item("I-MAX"), item("SUM")), List.of("K"));
        JavaNames.LocalScope locals = names.locals();
        String first = locals.counter();
        assertThat(first).isEqualTo("m");
        assertThat(locals.limit(first)).isEqualTo("mMax");
        assertThat(locals.temporary("sum")).isEqualTo("sum2");
    }

    @Test
    void aLimitNameThatClashesWithAFieldRulesTheCounterOut() {
        JavaNames names = map("P", List.of(item("I-MAX")), List.of());
        assertThat(names.locals().counter()).isEqualTo("j");
    }

    @Test
    void nestedLoopsGetDistinctCountersAndNamesAreReusedAfterRelease() {
        JavaNames.LocalScope locals = map("P", List.of(), List.of()).locals();
        String outer = locals.counter();
        String inner = locals.counter();
        assertThat(List.of(outer, inner)).containsExactly("i", "j");
        locals.release(inner);
        assertThat(locals.counter()).isEqualTo("j");
        locals.release("j");
        locals.release(outer);
        assertThat(locals.counter()).isEqualTo("i");
    }

    @Test
    void manyNestedLoopsEventuallyUseNumberedCounters() {
        JavaNames.LocalScope locals = map("P", List.of(), List.of()).locals();
        List<String> all = new java.util.ArrayList<>();
        for (int k = 0; k < 7; k++) {
            all.add(locals.counter());
        }
        assertThat(all).containsExactly("i", "j", "k", "m", "n", "i2", "j2");
        assertThat(all).doesNotHaveDuplicates();
    }

    @Test
    void freshMethodNamesAvoidEverythingTaken() {
        JavaNames names = map("P", List.of(item("MAIN-PARA-PART-2")), List.of("MAIN-PARA"));
        assertThat(names.freshMethod("mainParaPart2")).isEqualTo("mainParaPart2_2");
        assertThat(names.freshMethod("mainParaPart3")).isEqualTo("mainParaPart3");
        assertThat(names.freshMethod("mainParaPart3")).isEqualTo("mainParaPart3_2");
        assertThat(names.freshMethod("run")).isEqualTo("run_2");
    }

    @Test
    void localsNeverUseNamesTheEmitterWritesItself() {
        JavaNames.LocalScope locals = map("P", List.of(), List.of()).locals();
        assertThat(locals.temporary("args")).isNotEqualTo("args");
        assertThat(locals.temporary("stop")).isNotEqualTo("stop");
    }
}
