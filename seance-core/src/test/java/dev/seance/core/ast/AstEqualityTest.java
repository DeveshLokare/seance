package dev.seance.core.ast;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;

class AstEqualityTest {

    private static Identifier id(String name, int line) {
        return new Identifier(name, line, line + 7);
    }

    private static NumberLiteral num(String v) {
        return new NumberLiteral(new BigDecimal(v));
    }

    /** A program touching most node types; {@code line} varies every position field. */
    private static Program program(int line, String text) {
        List<DataItem> ws = List.of(
                new DataItem(1, "GRP", Optional.empty(), Optional.empty(), List.of(
                        new DataItem(5, "A", Optional.of(new NumericPic(3, 2, true)),
                                Optional.of(new NumericValue(new BigDecimal("1.5"))), List.of(), line, 1, line, 2),
                        new DataItem(5, "S", Optional.of(new AlphanumericPic(4)),
                                Optional.of(new FigurativeValue(Figurative.SPACE)), List.of(), line, 1, line, 2)),
                        line, 1, 0, 0),
                new DataItem(77, "B", Optional.of(new NumericPic(5, 0, false)),
                        Optional.of(new StringValue("x")), List.of(), line, 1, line, 2));
        Condition cond = new Or(
                new And(new Relational(id("A", line), RelOp.GT, num("1")),
                        new Not(new SignCondition(id("B", line), Sign.ZERO, true))),
                new Relational(new BinaryOp(BinOp.POW, id("A", line), num("2")), RelOp.LE,
                        new UnaryMinus(id("B", line))));
        List<Statement> stmts = List.of(
                new Move(new StringLiteral("hi"), List.of(id("S", line)), line, 8, text),
                new AddTo(List.of(id("A", line), num("2")), List.of(new RoundTarget("B", true, line, 9)), line, 8, text),
                new AddGiving(List.of(num("1")), new RoundTarget("B", false), line, 8, text),
                new SubtractFrom(List.of(num("1")), new RoundTarget("B", false), line, 8, text),
                new SubtractGiving(List.of(num("1")), id("A", line), new RoundTarget("B", false), line, 8, text),
                new MultiplyBy(num("2"), new RoundTarget("B", false), line, 8, text),
                new MultiplyGiving(id("A", line), num("3"), new RoundTarget("B", false), line, 8, text),
                new DivideInto(num("2"), new RoundTarget("B", false), line, 8, text),
                new DivideIntoGiving(num("2"), id("A", line), new RoundTarget("B", true), line, 8, text),
                new DivideByGiving(id("A", line), num("2"), new RoundTarget("B", true), line, 8, text),
                new Compute(id("B", line), true, new BinaryOp(BinOp.ADD, id("A", line), num("1")), line, 8, text),
                new If(cond, List.of(new Continue(line, 8, text)), List.of(new StopRun(line, 8, text)), line, 8, text),
                new Perform(Optional.of(id("P2", line)), new PerformTimes(num("3")), List.of(), line, 8, text),
                new Perform(Optional.empty(), new PerformVarying(id("B", line), num("1"), num("1"), cond),
                        List.of(new Display(List.of(id("B", line)), false, line, 8, text)), line, 8, text),
                new Display(List.of(new StringLiteral("x"), new FigurativeOperand(Figurative.ZERO), num("12.50")),
                        true, line, 8, text),
                new Accept(id("A", line), line, 8, text),
                new Goback(line, 8, text));
        return new Program("DEMO", ws, List.of(new Perform(Optional.of(id("P1", line)),
                new PerformUntil(cond), List.of(), line, 8, text)),
                List.of(new Paragraph("P1", stmts, line, 8), new Paragraph("P2", List.of(), line, 8)), line);
    }

    @Test
    void equalTreesCompareEqual() {
        assertThat(AstEquality.equal(program(1, "T"), program(1, "T"))).isTrue();
    }

    @Test
    void linesColumnsAndStatementTextAreIgnored() {
        Program a = program(1, "ORIGINAL TEXT");
        Program b = program(42, "other text");
        assertThat(a).isNotEqualTo(b); // record equals sees the positions
        assertThat(AstEquality.equal(a, b)).isTrue();
    }

    @Test
    void numericValuesCompareByValue() {
        assertThat(AstEquality.equal((Expression) num("1.5"), num("1.50"))).isTrue();
        assertThat(AstEquality.equal((Expression) num("1.5"), num("1.51"))).isFalse();
    }

    private static Program withParagraph1(Program p, UnaryOperator<List<Statement>> change) {
        Paragraph p1 = p.paragraphs().get(0);
        List<Paragraph> paras = List.of(new Paragraph(p1.name(), change.apply(p1.statements())), p.paragraphs().get(1));
        return new Program(p.programId(), p.workingStorage(), p.leadingStatements(), paras, p.line());
    }

    private static List<Statement> replace(List<Statement> list, int index, Statement s) {
        List<Statement> copy = new java.util.ArrayList<>(list);
        copy.set(index, s);
        return copy;
    }

    @Test
    void semanticDifferencesCompareUnequal() {
        Program base = program(1, "T");

        // operator
        Program op = withParagraph1(base, l -> replace(l, 10,
                new Compute(new Identifier("B"), true, new BinaryOp(BinOp.SUB, new Identifier("A"), num("1")), 1, 8, "T")));
        // operand
        Program operand = withParagraph1(base, l -> replace(l, 10,
                new Compute(new Identifier("B"), true, new BinaryOp(BinOp.ADD, new Identifier("A"), num("2")), 1, 8, "T")));
        // ROUNDED flag
        Program rounded = withParagraph1(base, l -> replace(l, 1,
                new AddTo(List.of(new Identifier("A"), num("2")), List.of(new RoundTarget("B", false)), 1, 8, "T")));
        // branch contents
        Program branch = withParagraph1(base, l -> {
            If orig = (If) l.get(11);
            return replace(l, 11, new If(orig.condition(), List.of(), orig.elseBranch(), 1, 8, "T"));
        });
        // statement kind
        Program kind = withParagraph1(base, l -> replace(l, 16, new StopRun(1, 8, "T")));
        // MOVE literal vs identifier
        Program moveSource = withParagraph1(base, l -> replace(l, 0,
                new Move(new Identifier("hi"), List.of(new Identifier("S")), 1, 8, "T")));
        // display flag
        Program noAdv = withParagraph1(base, l -> {
            Display d = (Display) l.get(14);
            return replace(l, 14, new Display(d.operands(), false, 1, 8, "T"));
        });
        // paragraph order
        Program order = new Program(base.programId(), base.workingStorage(), base.leadingStatements(),
                List.of(base.paragraphs().get(1), base.paragraphs().get(0)), 1);
        // PIC
        DataItem b77 = base.workingStorage().get(1);
        Program pic = new Program(base.programId(), List.of(base.workingStorage().get(0),
                new DataItem(77, "B", Optional.of(new NumericPic(5, 0, true)), b77.value(), List.of())),
                base.leadingStatements(), base.paragraphs(), 1);
        // VALUE
        Program value = new Program(base.programId(), List.of(base.workingStorage().get(0),
                new DataItem(77, "B", b77.pic(), Optional.of(new StringValue("y")), List.of())),
                base.leadingStatements(), base.paragraphs(), 1);
        // program id
        Program id = new Program("OTHER", base.workingStorage(), base.leadingStatements(), base.paragraphs(), 1);
        // leading statements
        Program leading = new Program(base.programId(), base.workingStorage(), List.of(), base.paragraphs(), 1);

        for (Program changed : List.of(op, operand, rounded, branch, kind, moveSource, noAdv, order, pic, value, id, leading)) {
            assertThat(AstEquality.equal(base, changed)).isFalse();
            assertThat(AstEquality.equal(changed, base)).isFalse();
        }
    }

    @Test
    void conditionStructureMatters() {
        Condition a = new Relational(new Identifier("A"), RelOp.EQ, num("1"));
        Condition b = new Relational(new Identifier("B"), RelOp.EQ, num("1"));
        assertThat(AstEquality.equal(new And(a, b), new And(a, b))).isTrue();
        assertThat(AstEquality.equal(new And(a, b), new Or(a, b))).isFalse();
        assertThat(AstEquality.equal(new And(a, b), new And(b, a))).isFalse();
        assertThat(AstEquality.equal(new Not(a), a)).isFalse();
        assertThat(AstEquality.equal(new SignCondition(new Identifier("A"), Sign.ZERO, false),
                new SignCondition(new Identifier("A"), Sign.ZERO, true))).isFalse();
        assertThat(AstEquality.equal(new Relational(new Identifier("A"), RelOp.EQ, num("1")),
                new Relational(new Identifier("A"), RelOp.NE, num("1")))).isFalse();
    }

    @Test
    void performKindsAreDistinguished() {
        Perform once = new Perform(Optional.of(new Identifier("P")), new PerformOnce(), List.of(), 1, 1, "");
        Perform times = new Perform(Optional.of(new Identifier("P")), new PerformTimes(num("1")), List.of(), 1, 1, "");
        Perform other = new Perform(Optional.of(new Identifier("Q")), new PerformOnce(), List.of(), 1, 1, "");
        assertThat(AstEquality.equal(once, once)).isTrue();
        assertThat(AstEquality.equal(once, times)).isFalse();
        assertThat(AstEquality.equal(once, other)).isFalse();
    }
}
