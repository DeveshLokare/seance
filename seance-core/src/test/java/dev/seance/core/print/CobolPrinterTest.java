package dev.seance.core.print;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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
import dev.seance.core.ast.Expression;
import dev.seance.core.ast.Figurative;
import dev.seance.core.ast.FigurativeValue;
import dev.seance.core.ast.Identifier;
import dev.seance.core.ast.If;
import dev.seance.core.ast.Not;
import dev.seance.core.ast.NumberLiteral;
import dev.seance.core.ast.NumericPic;
import dev.seance.core.ast.NumericValue;
import dev.seance.core.ast.Or;
import dev.seance.core.ast.Paragraph;
import dev.seance.core.ast.Perform;
import dev.seance.core.ast.PerformTimes;
import dev.seance.core.ast.Program;
import dev.seance.core.ast.RelOp;
import dev.seance.core.ast.Relational;
import dev.seance.core.ast.Statement;
import dev.seance.core.ast.StringLiteral;
import dev.seance.core.ast.StringValue;
import dev.seance.core.ast.UnaryMinus;
import dev.seance.core.parser.FrontEnd;
import dev.seance.core.samples.SampleFiles;

class CobolPrinterTest {

    private final CobolPrinter printer = new CobolPrinter();

    private static Identifier id(String n) {
        return new Identifier(n);
    }

    private static NumberLiteral num(String v) {
        return new NumberLiteral(new BigDecimal(v));
    }

    private static BinaryOp bin(BinOp op, Expression l, Expression r) {
        return new BinaryOp(op, l, r);
    }

    private static Program program(List<DataItem> data, Statement... statements) {
        return new Program("DEMO", data, List.of(statements), List.of(), 1);
    }

    private static Program program(Statement... statements) {
        return program(List.of(), statements);
    }

    /** Parses printed text back and checks it is structurally the same tree. */
    private Program roundTrip(Program p) {
        String text = printer.print(p);
        Program back = new FrontEnd().parse(text);
        assertThat(AstEquality.equal(back, p)).as("round trip of:%n%s", text).isTrue();
        assertThat(printer.print(back)).as("idempotent").isEqualTo(text);
        assertLayout(text);
        return back;
    }

    private static void assertLayout(String text) {
        for (String line : text.split("\n")) {
            assertThat(line).startsWith("       ");
            assertThat(line.length()).as("line '%s'", line).isLessThanOrEqualTo(72);
            assertThat(line).doesNotContain("\t");
        }
    }

    /** Code-area text of the procedure division statements, one string per line, without indentation. */
    private String procedureCode(Program p) {
        String text = printer.print(p);
        List<String> lines = text.lines().map(l -> l.substring(7).strip()).toList();
        int start = lines.indexOf("PROCEDURE DIVISION.");
        return String.join("\n", lines.subList(start + 1, lines.size()));
    }

    private String exprText(Expression e) {
        String code = procedureCode(program(new Compute(id("X"), false, e, 0, 0, "")));
        return code.substring("COMPUTE X = ".length(), code.length() - 1);
    }

    private String condText(Condition c) {
        String code = procedureCode(program(new If(c, List.of(new Continue(0, 0, "")), List.of(), 0, 0, "")));
        return code.substring("IF ".length(), code.indexOf('\n'));
    }

    @Test
    void printsDivisionsDataItemsAndFixedLayout() {
        List<DataItem> data = List.of(
                new DataItem(1, "GRP", Optional.empty(), Optional.empty(), List.of(
                        new DataItem(5, "AMOUNT", Optional.of(new NumericPic(5, 2, true)),
                                Optional.of(new NumericValue(new BigDecimal("-12.50"))), List.of()),
                        new DataItem(5, "NAME", Optional.of(new AlphanumericPic(10)),
                                Optional.of(new StringValue("It's")), List.of()))),
                new DataItem(77, "FRACTION", Optional.of(new NumericPic(0, 3, false)),
                        Optional.of(new FigurativeValue(Figurative.ZERO)), List.of()),
                new DataItem(77, "SPACER", Optional.of(new AlphanumericPic(1)),
                        Optional.of(new FigurativeValue(Figurative.SPACE)), List.of()));
        Program p = new Program("DEMO", data, List.of(new Display(List.of(new StringLiteral("Hi")), false, 0, 0, "")),
                List.of(new Paragraph("MAIN-PARA", List.of(new Continue(0, 0, ""))), new Paragraph("EMPTY", List.of())), 1);
        assertThat(printer.print(p)).isEqualTo("""
                       IDENTIFICATION DIVISION.
                       PROGRAM-ID. DEMO.
                       DATA DIVISION.
                       WORKING-STORAGE SECTION.
                       01 GRP.
                           05 AMOUNT PIC S9(5)V9(2) VALUE -12.50.
                           05 NAME PIC X(10) VALUE 'It''s'.
                       77 FRACTION PIC V9(3) VALUE ZERO.
                       77 SPACER PIC X(1) VALUE SPACES.
                       PROCEDURE DIVISION.
                           DISPLAY 'Hi'.
                       MAIN-PARA.
                           CONTINUE.
                       EMPTY.
                """);
        roundTrip(p);
    }

    @Test
    void omitsDataDivisionWithoutItems() {
        String text = printer.print(program(new Continue(0, 0, "")));
        assertThat(text).doesNotContain("DATA DIVISION").contains("PROCEDURE DIVISION.");
        roundTrip(program());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "MOVE 'A' TO X Y",
            "MOVE SPACES TO X",
            "MOVE ZERO TO X",
            "MOVE -1.50 TO X",
            "ADD 1 A TO B ROUNDED C",
            "ADD A B GIVING C ROUNDED",
            "SUBTRACT 1 FROM B",
            "SUBTRACT A B FROM 100 GIVING C ROUNDED",
            "MULTIPLY 2 BY B ROUNDED",
            "MULTIPLY A BY 3 GIVING C",
            "DIVIDE 4 INTO B",
            "DIVIDE A INTO B GIVING C ROUNDED",
            "DIVIDE A BY B GIVING C",
            "COMPUTE X ROUNDED = A + 1",
            "DISPLAY 'Total: ' X 12.50 ZERO SPACES",
            "DISPLAY 'A' WITH NO ADVANCING",
            "ACCEPT X",
            "STOP RUN",
            "GOBACK",
            "CONTINUE",
            "PERFORM P",
            "PERFORM P 3 TIMES",
            "PERFORM P N TIMES",
            "PERFORM P UNTIL X > 3",
            "PERFORM P VARYING I FROM 1 BY 2 UNTIL I > 9",
    })
    void printsEachSimpleStatementCanonically(String statement) {
        Program parsed = new FrontEnd().parse(wrap(statement));
        assertThat(procedureCode(parsed)).isEqualTo(statement + ".\nP.");
        roundTrip(parsed);
    }

    /** A program with one leading statement and an empty paragraph P. */
    private static String wrap(String statement) {
        return "       IDENTIFICATION DIVISION.\n       PROGRAM-ID. DEMO.\n       PROCEDURE DIVISION.\n"
                + "           " + statement + ".\n       P.\n";
    }

    @Test
    void ifAndInlinePerformGetExplicitTerminators() {
        Program parsed = new FrontEnd().parse(wrap(
                "IF A = 1 IF B = 2 DISPLAY 'X'\n           ELSE PERFORM 2 TIMES DISPLAY 'Y'"
                        + "\n           END-PERFORM"));
        assertThat(procedureCode(parsed)).isEqualTo("""
                IF A = 1
                IF B = 2
                DISPLAY 'X'
                ELSE
                PERFORM 2 TIMES
                DISPLAY 'Y'
                END-PERFORM
                END-IF
                END-IF.
                P.""");
        roundTrip(parsed);
    }

    @Test
    void nestedBlocksAreIndented() {
        Program parsed = new FrontEnd().parse(wrap("PERFORM UNTIL A > 1 IF A = 1 CONTINUE END-IF END-PERFORM"));
        String text = printer.print(parsed);
        assertThat(text).contains("""
                           PERFORM UNTIL A > 1
                              IF A = 1
                                 CONTINUE
                              END-IF
                           END-PERFORM.
                """);
    }

    @Test
    void expressionParenthesisation() {
        assertThat(exprText(bin(BinOp.SUB, id("A"), bin(BinOp.SUB, id("B"), id("C"))))).isEqualTo("A - (B - C)");
        assertThat(exprText(bin(BinOp.SUB, bin(BinOp.SUB, id("A"), id("B")), id("C")))).isEqualTo("A - B - C");
        assertThat(exprText(bin(BinOp.POW, bin(BinOp.POW, id("A"), id("B")), id("C")))).isEqualTo("(A ** B) ** C");
        assertThat(exprText(bin(BinOp.POW, id("A"), bin(BinOp.POW, id("B"), id("C"))))).isEqualTo("A ** B ** C");
        assertThat(exprText(bin(BinOp.POW, new UnaryMinus(id("A")), num("2")))).isEqualTo("(- A) ** 2");
        assertThat(exprText(new UnaryMinus(bin(BinOp.POW, id("A"), num("2"))))).isEqualTo("- (A ** 2)");
        assertThat(exprText(bin(BinOp.MUL, bin(BinOp.ADD, id("A"), id("B")), id("C")))).isEqualTo("(A + B) * C");
        assertThat(exprText(bin(BinOp.DIV, id("A"), bin(BinOp.MUL, id("B"), id("C"))))).isEqualTo("A / (B * C)");
        assertThat(exprText(bin(BinOp.ADD, id("A"), bin(BinOp.MUL, id("B"), id("C"))))).isEqualTo("A + B * C");
        assertThat(exprText(new UnaryMinus(new UnaryMinus(id("A"))))).isEqualTo("- (- A)");
        assertThat(exprText(new UnaryMinus(num("5")))).isEqualTo("- 5");
        assertThat(exprText(new UnaryMinus(num("-5")))).isEqualTo("- -5");
        assertThat(exprText(bin(BinOp.SUB, id("A"), num("-5")))).isEqualTo("A - -5");
        assertThat(exprText(bin(BinOp.POW, id("A"), new UnaryMinus(id("B"))))).isEqualTo("A ** - B");
        assertThat(exprText(bin(BinOp.MUL, id("A"), new UnaryMinus(id("B"))))).isEqualTo("A * - B");
    }

    @Test
    void parenthesisedExpressionsRoundTrip() {
        List<Expression> cases = List.of(
                bin(BinOp.SUB, id("A"), bin(BinOp.SUB, id("B"), id("C"))),
                bin(BinOp.POW, bin(BinOp.POW, id("A"), id("B")), id("C")),
                bin(BinOp.POW, new UnaryMinus(id("A")), num("2")),
                new UnaryMinus(bin(BinOp.POW, id("A"), num("2"))),
                new UnaryMinus(new UnaryMinus(id("A"))),
                new UnaryMinus(num("5")),
                new UnaryMinus(num("-5")),
                bin(BinOp.DIV, id("A"), bin(BinOp.DIV, id("B"), new UnaryMinus(bin(BinOp.ADD, id("C"), num("0.5"))))),
                bin(BinOp.POW, num("-2"), num("3")));
        for (Expression e : cases) {
            roundTrip(program(new Compute(id("X"), true, e, 0, 0, "")));
        }
    }

    @Test
    void conditionParenthesisation() {
        Condition a = new Relational(id("A"), RelOp.EQ, num("1"));
        Condition b = new Relational(id("B"), RelOp.EQ, num("2"));
        Condition c = new Relational(id("C"), RelOp.NE, num("3"));
        assertThat(condText(new Not(new And(a, b)))).isEqualTo("NOT (A = 1 AND B = 2)");
        assertThat(condText(new And(new Or(a, b), c))).isEqualTo("(A = 1 OR B = 2) AND C NOT = 3");
        assertThat(condText(new Or(a, new And(b, c)))).isEqualTo("A = 1 OR B = 2 AND C NOT = 3");
        assertThat(condText(new Or(a, new Or(b, c)))).isEqualTo("A = 1 OR (B = 2 OR C NOT = 3)");
        assertThat(condText(new Not(new Not(a)))).isEqualTo("NOT (NOT A = 1)");
        assertThat(condText(new And(a, new Not(b)))).isEqualTo("A = 1 AND NOT B = 2");
        Condition exprLeft = new Relational(bin(BinOp.MUL, bin(BinOp.ADD, id("A"), id("B")), id("C")), RelOp.GT, num("1"));
        assertThat(condText(new Not(exprLeft))).isEqualTo("NOT (A + B) * C > 1");
        for (Condition cond : List.of(new Not(new And(a, b)), new And(new Or(a, b), c), new Or(a, new Or(b, c)),
                new Not(new Not(a)), new Not(exprLeft), new And(new Not(exprLeft), new Or(new Not(a), b)))) {
            roundTrip(program(new If(cond, List.of(new Continue(0, 0, "")), List.of(), 0, 0, "")));
        }
    }

    @Test
    void literalsKeepCaseAndDoubleDelimiters() {
        Program p = program(new Display(List.of(new StringLiteral("say 'hi' \"there\""), new StringLiteral("")),
                false, 0, 0, ""));
        assertThat(procedureCode(p)).startsWith("DISPLAY 'say ''hi'' \"there\"' ''.");
        roundTrip(p);
    }

    @Test
    void longStatementsWrapAtTokenBoundaries() {
        List<Expression> terms = List.of(id("FIRST-AMOUNT-FIELD"), id("SECOND-AMOUNT-FIELD"), id("THIRD-AMOUNT-FIELD"),
                id("FOURTH-AMOUNT-FIELD"), new StringLiteral("x".repeat(50)), id("FIFTH-AMOUNT-FIELD"));
        Expression sum = terms.get(0);
        for (int i = 1; i < terms.size(); i++) {
            sum = bin(BinOp.ADD, sum, terms.get(i));
        }
        Program p = program(new Compute(id("TOTAL"), false, sum, 0, 0, ""),
                new Display(List.of(new StringLiteral("y".repeat(60)), new StringLiteral("z".repeat(60))), true, 0, 0, ""));
        String text = printer.print(p);
        assertThat(text.lines().count()).isGreaterThan(6);
        assertThat(text).contains("'" + "x".repeat(50) + "'").contains("'" + "y".repeat(60) + "'");
        roundTrip(p);
    }

    @Test
    void deepNestingStaysInsideTheCodeArea() {
        Statement s = new Continue(0, 0, "");
        for (int i = 0; i < 30; i++) {
            s = new If(new Relational(id("A-VERY-LONG-NAME"), RelOp.GT, num("123456789")), List.of(s),
                    List.of(new Continue(0, 0, "")), 0, 0, "");
        }
        roundTrip(program(s));
    }

    @Test
    void outOfLinePerformRoundTrips() {
        Program p = new Program("DEMO", List.of(), List.of(new Perform(Optional.of(id("P")), new PerformTimes(num("3")),
                List.of(), 0, 0, "")), List.of(new Paragraph("P", List.of())), 1);
        roundTrip(p);
    }

    @Test
    void samplesRoundTrip() {
        for (var file : SampleFiles.cblFiles()) {
            roundTrip(new FrontEnd().parse(SampleFiles.read(file)));
        }
    }
}
