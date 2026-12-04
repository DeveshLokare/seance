package dev.seance.core.gen;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;

import dev.seance.core.ast.Accept;
import dev.seance.core.ast.AddGiving;
import dev.seance.core.ast.AddTo;
import dev.seance.core.ast.AlphanumericPic;
import dev.seance.core.ast.And;
import dev.seance.core.ast.BinOp;
import dev.seance.core.ast.BinaryOp;
import dev.seance.core.ast.Compute;
import dev.seance.core.ast.Condition;
import dev.seance.core.ast.Continue;
import dev.seance.core.ast.DataItem;
import dev.seance.core.ast.Display;
import dev.seance.core.ast.DisplayOperand;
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
import dev.seance.core.ast.NumberLiteral;
import dev.seance.core.ast.NumericPic;
import dev.seance.core.ast.NumericValue;
import dev.seance.core.ast.Operand;
import dev.seance.core.ast.Or;
import dev.seance.core.ast.Paragraph;
import dev.seance.core.ast.Perform;
import dev.seance.core.ast.PerformKind;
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
import dev.seance.core.ast.Value;

/**
 * Generates Programs that the Validator accepts and that cover every supported statement, expression,
 * condition, data item and VALUE form. Identifiers come from the declared items and are used
 * type-correctly; the PERFORM graph is acyclic (paragraph i only PERFORMs paragraphs after it);
 * nesting is bounded and literals are short enough to fit on one printed line.
 */
public final class ProgramArbitraries {

    private ProgramArbitraries() {
    }

    public static Arbitrary<Program> arbitraryProgram() {
        return Arbitraries.randomValue(random -> new Builder(random).program());
    }

    /** Deterministic generation from a seed (used by the performance test and regression examples). */
    public static Program program(long seed) {
        return new Builder(new Random(seed)).program();
    }

    /** One leaf data item with its type, as the generator tracks it. */
    private record Item(String name, NumericPic numeric, AlphanumericPic alnum) {
        boolean isNumeric() {
            return numeric != null;
        }

        boolean fractionOnly() {
            return numeric != null && numeric.intDigits() == 0;
        }

        boolean unsignedInteger() {
            return numeric != null && !numeric.signed() && numeric.decDigits() == 0;
        }
    }

    static final class Builder {
        private static final int FRACTION_ONLY_ACCEPT_ODDS = 400;
        private static final int MAX_STATEMENT_DEPTH = 2;
        private static final int MAX_EXPR_DEPTH = 3;
        private static final int MAX_COND_DEPTH = 2;

        private final Random r;
        private final List<Item> numeric = new ArrayList<>();
        private final List<Item> alnum = new ArrayList<>();
        private final List<String> paragraphNames = new ArrayList<>();
        private int nameCounter;

        private boolean inCondition;

        Builder(Random random) {
            this.r = random;
        }

        Program program() {
            List<DataItem> ws = dataDivision();
            int paragraphCount = r.nextInt(5);
            for (int i = 1; i <= paragraphCount; i++) {
                paragraphNames.add("PARA-" + i);
            }
            List<Statement> leading = statements(0, 0, 4);
            List<Paragraph> paragraphs = new ArrayList<>();
            for (int i = 0; i < paragraphCount; i++) {
                paragraphs.add(new Paragraph(paragraphNames.get(i), statements(0, i + 1, 4)));
            }
            return new Program("PROG-" + r.nextInt(1000), ws, leading, paragraphs, 0);
        }

        // ------------------------------------------------------------ data

        private String name(String prefix) {
            return prefix + (++nameCounter);
        }

        private List<DataItem> dataDivision() {
            List<DataItem> top = new ArrayList<>();
            // Guaranteed items so every statement form can be generated.
            top.add(leaf(77, "N", new NumericPic(1 + r.nextInt(5), 0, false)));
            top.add(leaf(77, "N", new NumericPic(1 + r.nextInt(5), 0, false)));
            top.add(leaf(77, "S", new NumericPic(1 + r.nextInt(5), 1 + r.nextInt(3), true)));
            top.add(leaf(77, "X", new AlphanumericPic(1 + r.nextInt(20))));
            top.add(leaf(77, "X", new AlphanumericPic(1 + r.nextInt(20))));
            int groups = r.nextInt(3);
            for (int g = 0; g < groups; g++) {
                top.add(group(1, 0));
            }
            int extra = r.nextInt(3);
            for (int i = 0; i < extra; i++) {
                top.add(leaf(r.nextBoolean() ? 1 : 77, r.nextBoolean() ? "N" : "X", null));
            }
            java.util.Collections.shuffle(top, r);
            return top;
        }

        private DataItem group(int level, int depth) {
            String name = name("G");
            int childLevel = level == 1 ? 5 : level + 5;
            int children = 1 + r.nextInt(3);
            List<DataItem> kids = new ArrayList<>();
            for (int i = 0; i < children; i++) {
                if (depth < 2 && r.nextInt(4) == 0) {
                    kids.add(group(childLevel, depth + 1));
                } else {
                    kids.add(leaf(childLevel, r.nextBoolean() ? "N" : "X", null));
                }
            }
            return new DataItem(level, name, Optional.empty(), Optional.empty(), kids);
        }

        /** @param pic null for a random PIC of the prefix's kind */
        private DataItem leaf(int level, String prefix, Object pic) {
            String name = name(prefix);
            if (prefix.equals("X")) {
                AlphanumericPic a = pic != null ? (AlphanumericPic) pic : new AlphanumericPic(1 + r.nextInt(20));
                alnum.add(new Item(name, null, a));
                return new DataItem(level, name, Optional.of(a), alnumValue(a), List.of());
            }
            NumericPic n = pic != null ? (NumericPic) pic : randomNumericPic();
            numeric.add(new Item(name, n, null));
            return new DataItem(level, name, Optional.of(n), numericValue(n), List.of());
        }

        private NumericPic randomNumericPic() {
            int i = r.nextInt(10);
            int d = r.nextInt(5);
            if (i + d == 0) {
                i = 1;
            }
            return new NumericPic(i, d, r.nextBoolean());
        }

        private Optional<Value> numericValue(NumericPic pic) {
            return switch (r.nextInt(3)) {
                case 0 -> Optional.empty();
                case 1 -> Optional.of(new FigurativeValue(Figurative.ZERO));
                default -> Optional.of(new NumericValue(fitting(pic)));
            };
        }

        /** A value that fits the PIC: at most intDigits integer digits, decDigits decimals, sign if signed. */
        private BigDecimal fitting(NumericPic pic) {
            int digits = pic.intDigits() + pic.decDigits();
            BigInteger unscaled = new BigInteger(digits * 3, r).mod(BigInteger.TEN.pow(digits));
            if (pic.signed() && r.nextBoolean()) {
                unscaled = unscaled.negate();
            }
            return new BigDecimal(unscaled, pic.decDigits());
        }

        private Optional<Value> alnumValue(AlphanumericPic pic) {
            return switch (r.nextInt(5)) {
                case 0 -> Optional.empty();
                case 1 -> Optional.of(new FigurativeValue(Figurative.SPACE));
                case 2 -> Optional.of(new FigurativeValue(Figurative.ZERO));
                default -> Optional.of(new StringValue(text(Math.min(pic.length(), 12))));
            };
        }

        // ------------------------------------------------------------ statements

        /**
         * @param firstTarget paragraphs with index >= firstTarget may be PERFORMed (keeps the graph acyclic)
         */
        private List<Statement> statements(int depth, int firstTarget, int max) {
            int n = r.nextInt(max + 1);
            List<Statement> out = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                out.add(statement(depth, firstTarget));
            }
            return out;
        }

        /** An IF that GnuCOBOL accepts: an empty THEN needs a non-empty ELSE, and an empty ELSE is not allowed. */
        private Statement ifStatement(int depth, int firstTarget) {
            Condition condition = condition(0);
            List<Statement> thenBranch = statements(depth + 1, firstTarget, 3);
            List<Statement> elseBranch = r.nextBoolean() ? List.of() : statements(depth + 1, firstTarget, 2);
            if (thenBranch.isEmpty() && elseBranch.isEmpty()) {
                thenBranch = List.of(new Continue(0, 0, ""));
            }
            return new If(condition, thenBranch, elseBranch, 0, 0, "");
        }
        private static final int STATEMENT_KINDS = 22;

        private Statement statement(int depth, int firstTarget) {
            int kind = r.nextInt(STATEMENT_KINDS);
            if (depth >= MAX_STATEMENT_DEPTH && (kind == 11 || kind == 13)) {
                kind = 0;
            }
            boolean canPerform = firstTarget < paragraphNames.size();
            return switch (kind) {
                case 0 -> move();
                case 1 -> new AddTo(numericOperands(), roundTargets(), 0, 0, "");
                case 2 -> new AddGiving(numericOperands(), roundTarget(), 0, 0, "");
                case 3 -> new SubtractFrom(numericOperands(), roundTarget(), 0, 0, "");
                case 4 -> new SubtractGiving(numericOperands(), numericOperand(), roundTarget(), 0, 0, "");
                case 5 -> new MultiplyBy(numericOperand(), roundTarget(), 0, 0, "");
                case 6 -> new MultiplyGiving(numericOperand(), numericOperand(), roundTarget(), 0, 0, "");
                case 7 -> new DivideInto(numericOperand(), roundTarget(), 0, 0, "");
                case 8 -> new DivideIntoGiving(numericOperand(), numericOperand(), roundTarget(), 0, 0, "");
                case 9 -> new DivideByGiving(numericOperand(), numericOperand(), roundTarget(), 0, 0, "");
                case 10 -> new Compute(numericRef(), r.nextBoolean(), expression(0), 0, 0, "");
                case 11 -> ifStatement(depth, firstTarget);
                case 12 -> canPerform
                        ? new Perform(Optional.of(new Identifier(paragraphNames.get(
                                firstTarget + r.nextInt(paragraphNames.size() - firstTarget)))), performKind(true),
                                List.of(), 0, 0, "")
                        : new Continue(0, 0, "");
                case 13 -> new Perform(Optional.empty(), performKind(false), statements(depth + 1, firstTarget, 3),
                        0, 0, "");
                case 14, 15 -> display();
                case 16 -> new Accept(new Identifier(acceptTarget().name()), 0, 0, "");
                case 17 -> new StopRun(0, 0, "");
                case 18 -> new Goback(0, 0, "");
                case 19 -> new Continue(0, 0, "");
                case 20 -> new Compute(numericRef(), false, expression(MAX_EXPR_DEPTH - 1), 0, 0, "");
                default -> move();
            };
        }

        private Statement move() {
            if (r.nextBoolean()) {
                DisplayOperand source = switch (r.nextInt(3)) {
                    case 0 -> numericRef();
                    case 1 -> numberLiteral();
                    default -> new FigurativeOperand(Figurative.ZERO);
                };
                return new Move(source, targets(numeric), 0, 0, "");
            }
            List<Item> unsignedInts = numeric.stream().filter(Item::unsignedInteger).toList();
            DisplayOperand source = switch (r.nextInt(6)) {
                case 0 -> new Identifier(pick(alnum).name());
                case 1 -> new StringLiteral(text(10));
                case 2 -> new FigurativeOperand(Figurative.SPACE);
                case 3 -> new FigurativeOperand(Figurative.ZERO);
                case 4 -> new Identifier(pick(unsignedInts).name());
                default -> new NumberLiteral(BigDecimal.valueOf(r.nextInt(100000)));
            };
            return new Move(source, targets(alnum), 0, 0, "");
        }

        private List<Identifier> targets(List<Item> pool) {
            int n = 1 + r.nextInt(3);
            List<Identifier> out = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                out.add(new Identifier(pick(pool).name()));
            }
            return out;
        }

        private Statement display() {
            int n = 1 + r.nextInt(3);
            List<DisplayOperand> ops = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                ops.add(switch (r.nextInt(5)) {
                    case 0 -> new Identifier(anyItem().name());
                    case 1 -> numberLiteral();
                    case 2 -> new StringLiteral(text(15));
                    case 3 -> new FigurativeOperand(r.nextBoolean() ? Figurative.ZERO : Figurative.SPACE);
                    default -> new Identifier(anyItem().name());
                });
            }
            return new Display(ops, r.nextBoolean(), 0, 0, "");
        }

        private PerformKind performKind(boolean outOfLine) {
            int k = r.nextInt(outOfLine ? 4 : 3);
            return switch (k) {
                case 0 -> new PerformTimes(integerCount());
                case 1 -> new PerformUntil(condition(0));
                case 2 -> new PerformVarying(numericRef(), numericOperand(), numericOperand(), condition(0));
                default -> new PerformOnce();
            };
        }

        private List<Operand> numericOperands() {
            int n = 1 + r.nextInt(3);
            List<Operand> out = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                out.add(numericOperand());
            }
            return out;
        }

        private Operand numericOperand() {
            return r.nextBoolean() ? numericRef() : numberLiteral();
        }

        private List<RoundTarget> roundTargets() {
            int n = 1 + r.nextInt(2);
            List<RoundTarget> out = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                out.add(roundTarget());
            }
            return out;
        }

        private RoundTarget roundTarget() {
            return new RoundTarget(pick(numeric).name(), r.nextBoolean());
        }

        /** A PERFORM TIMES count: an integer item (no decimal digits) or an integer literal. */
        private Operand integerCount() {
            List<Item> integers = numeric.stream().filter(i -> i.numeric().decDigits() == 0).toList();
            if (integers.isEmpty() || r.nextBoolean()) {
                return new NumberLiteral(BigDecimal.valueOf(r.nextInt(6)));
            }
            return new Identifier(pick(integers).name());
        }

        private Identifier numericRef() {
            return new Identifier(pick(numeric).name());
        }

        /**
         * An ACCEPT target. A numeric target is fraction-only (no integer digit) only 1 in
         * {@link #FRACTION_ONLY_ACCEPT_ODDS} times: no non-empty line fits such a target, so it always gets the
         * empty line and tests little. Data items and other statements keep the old PIC rates.
         */
        private Item acceptTarget() {
            if (r.nextBoolean()) {
                return pick(alnum);
            }
            List<Item> fractionOnly = numeric.stream().filter(Item::fractionOnly).toList();
            if (r.nextInt(FRACTION_ONLY_ACCEPT_ODDS) == 0 && !fractionOnly.isEmpty()) {
                return pick(fractionOnly);
            }
            return pick(numeric.stream().filter(i -> !i.fractionOnly()).toList());
        }

        private Item anyItem() {
            return r.nextBoolean() ? pick(numeric) : pick(alnum);
        }

        private NumberLiteral numberLiteral() {
            int scale = r.nextInt(4);
            long unscaled = r.nextInt(1_000_000);
            if (r.nextInt(3) == 0) {
                unscaled = -unscaled;
            }
            return new NumberLiteral(BigDecimal.valueOf(unscaled, scale));
        }

        // ------------------------------------------------------------ expressions and conditions

        private Expression expression(int depth) {
            if (depth >= MAX_EXPR_DEPTH || r.nextInt(3) == 0) {
                return switch (r.nextInt(6)) {
                    case 0, 1, 2 -> numericRef();
                    case 3, 4 -> numberLiteral();
                    default -> new FigurativeOperand(Figurative.ZERO);
                };
            }
            return switch (r.nextInt(7)) {
                case 0 -> new BinaryOp(BinOp.ADD, expression(depth + 1), expression(depth + 1));
                case 1 -> new BinaryOp(BinOp.SUB, expression(depth + 1), expression(depth + 1));
                case 2 -> new BinaryOp(BinOp.MUL, expression(depth + 1), expression(depth + 1));
                case 3 -> inCondition
                        // The Validator rejects a condition that divides by anything but a non-zero literal.
                        ? new BinaryOp(BinOp.DIV, expression(depth + 1), new NumberLiteral(BigDecimal.valueOf(1 + r.nextInt(9))))
                        : new BinaryOp(BinOp.DIV, expression(depth + 1), expression(depth + 1));
                case 4 -> new BinaryOp(BinOp.POW, expression(depth + 1),
                        new NumberLiteral(BigDecimal.valueOf(r.nextInt(4))));
                default -> new UnaryMinus(expression(depth + 1));
            };
        }

        private Condition condition(int depth) {
            if (depth >= MAX_COND_DEPTH || r.nextInt(2) == 0) {
                return simpleCondition();
            }
            return switch (r.nextInt(3)) {
                case 0 -> new And(condition(depth + 1), condition(depth + 1));
                case 1 -> new Or(condition(depth + 1), condition(depth + 1));
                default -> new Not(condition(depth + 1));
            };
        }

        private Condition simpleCondition() {
            inCondition = true;
            try {
                RelOp op = RelOp.values()[r.nextInt(RelOp.values().length)];
                return switch (r.nextInt(3)) {
                    case 0 -> new Relational(expression(1), op, expression(1));
                    case 1 -> new Relational(alnumComparand(), op, alnumComparand());
                    default -> new SignCondition(expression(1), Sign.values()[r.nextInt(3)], r.nextBoolean());
                };
            } finally {
                inCondition = false;
            }
        }

        private Expression alnumComparand() {
            return switch (r.nextInt(4)) {
                case 0, 1 -> new Identifier(pick(alnum).name());
                case 2 -> new StringLiteral(text(8));
                default -> new FigurativeOperand(r.nextBoolean() ? Figurative.SPACE : Figurative.ZERO);
            };
        }

        // ------------------------------------------------------------ helpers

        private <T> T pick(List<T> list) {
            return list.get(r.nextInt(list.size()));
        }

        /** Printable ASCII including both quote characters, so delimiter doubling is exercised. */
        private String text(int maxLength) {
            int n = r.nextInt(maxLength + 1);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < n; i++) {
                int pick = r.nextInt(10);
                char c = switch (pick) {
                    case 0 -> '\'';
                    case 1 -> '"';
                    case 2 -> ' ';
                    default -> (char) (0x21 + r.nextInt(0x7e - 0x21 + 1));
                };
                sb.append(c);
            }
            return sb.toString();
        }
    }
}
