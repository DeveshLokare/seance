package dev.seance.core.ast;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.function.BiPredicate;

/**
 * Structural equality of ASTs that ignores source positions (lines, columns) and Statement_Text
 * (Req 7.10). Numeric values compare by {@link BigDecimal#compareTo}, so {@code 1.5} equals
 * {@code 1.50}.
 */
public final class AstEquality {

    private AstEquality() {
    }

    public static boolean equal(Program a, Program b) {
        return a.programId().equals(b.programId())
                && list(a.workingStorage(), b.workingStorage(), AstEquality::equal)
                && list(a.leadingStatements(), b.leadingStatements(), AstEquality::equal)
                && list(a.paragraphs(), b.paragraphs(), AstEquality::equal);
    }

    public static boolean equal(Paragraph a, Paragraph b) {
        return a.name().equals(b.name()) && list(a.statements(), b.statements(), AstEquality::equal);
    }

    public static boolean equal(DataItem a, DataItem b) {
        return a.level() == b.level()
                && a.name().equals(b.name())
                && a.pic().equals(b.pic())
                && optional(a.value(), b.value(), AstEquality::equal)
                && list(a.children(), b.children(), AstEquality::equal);
    }

    public static boolean equal(Value a, Value b) {
        return switch (a) {
            case NumericValue x -> b instanceof NumericValue y && num(x.value(), y.value());
            case StringValue x -> b instanceof StringValue y && x.value().equals(y.value());
            case FigurativeValue x -> b instanceof FigurativeValue y && x.kind() == y.kind();
        };
    }

    public static boolean equal(Statement a, Statement b) {
        return switch (a) {
            case Move x -> b instanceof Move y
                    && equal(x.source(), y.source())
                    && list(x.targets(), y.targets(), AstEquality::equal);
            case AddTo x -> b instanceof AddTo y
                    && list(x.addends(), y.addends(), AstEquality::equal)
                    && list(x.targets(), y.targets(), AstEquality::equal);
            case AddGiving x -> b instanceof AddGiving y
                    && list(x.addends(), y.addends(), AstEquality::equal)
                    && equal(x.giving(), y.giving());
            case SubtractFrom x -> b instanceof SubtractFrom y
                    && list(x.subtrahends(), y.subtrahends(), AstEquality::equal)
                    && equal(x.target(), y.target());
            case SubtractGiving x -> b instanceof SubtractGiving y
                    && list(x.subtrahends(), y.subtrahends(), AstEquality::equal)
                    && equal(x.minuend(), y.minuend())
                    && equal(x.giving(), y.giving());
            case MultiplyBy x -> b instanceof MultiplyBy y
                    && equal(x.multiplier(), y.multiplier())
                    && equal(x.target(), y.target());
            case MultiplyGiving x -> b instanceof MultiplyGiving y
                    && equal(x.a(), y.a())
                    && equal(x.b(), y.b())
                    && equal(x.giving(), y.giving());
            case DivideInto x -> b instanceof DivideInto y
                    && equal(x.divisor(), y.divisor())
                    && equal(x.target(), y.target());
            case DivideIntoGiving x -> b instanceof DivideIntoGiving y
                    && equal(x.divisor(), y.divisor())
                    && equal(x.dividend(), y.dividend())
                    && equal(x.giving(), y.giving());
            case DivideByGiving x -> b instanceof DivideByGiving y
                    && equal(x.dividend(), y.dividend())
                    && equal(x.divisor(), y.divisor())
                    && equal(x.giving(), y.giving());
            case Compute x -> b instanceof Compute y
                    && equal(x.target(), y.target())
                    && x.rounded() == y.rounded()
                    && equal(x.expr(), y.expr());
            case If x -> b instanceof If y
                    && equal(x.condition(), y.condition())
                    && list(x.thenBranch(), y.thenBranch(), AstEquality::equal)
                    && list(x.elseBranch(), y.elseBranch(), AstEquality::equal);
            case Perform x -> b instanceof Perform y
                    && optional(x.paragraph(), y.paragraph(), AstEquality::equal)
                    && equal(x.kind(), y.kind())
                    && list(x.inlineBody(), y.inlineBody(), AstEquality::equal);
            case Display x -> b instanceof Display y
                    && x.noAdvancing() == y.noAdvancing()
                    && list(x.operands(), y.operands(), AstEquality::equal);
            case Accept x -> b instanceof Accept y && equal(x.target(), y.target());
            case StopRun x -> b instanceof StopRun;
            case Goback x -> b instanceof Goback;
            case Continue x -> b instanceof Continue;
        };
    }

    public static boolean equal(PerformKind a, PerformKind b) {
        return switch (a) {
            case PerformOnce x -> b instanceof PerformOnce;
            case PerformTimes x -> b instanceof PerformTimes y && equal(x.count(), y.count());
            case PerformUntil x -> b instanceof PerformUntil y && equal(x.until(), y.until());
            case PerformVarying x -> b instanceof PerformVarying y
                    && equal(x.control(), y.control())
                    && equal(x.from(), y.from())
                    && equal(x.by(), y.by())
                    && equal(x.until(), y.until());
        };
    }

    public static boolean equal(RoundTarget a, RoundTarget b) {
        return a.name().equals(b.name()) && a.rounded() == b.rounded();
    }

    public static boolean equal(Expression a, Expression b) {
        return switch (a) {
            case NumberLiteral x -> b instanceof NumberLiteral y && num(x.value(), y.value());
            case Identifier x -> b instanceof Identifier y && x.name().equals(y.name());
            case UnaryMinus x -> b instanceof UnaryMinus y && equal(x.operand(), y.operand());
            case BinaryOp x -> b instanceof BinaryOp y
                    && x.op() == y.op()
                    && equal(x.left(), y.left())
                    && equal(x.right(), y.right());
            case StringLiteral x -> b instanceof StringLiteral y && x.value().equals(y.value());
            case FigurativeOperand x -> b instanceof FigurativeOperand y && x.kind() == y.kind();
        };
    }

    public static boolean equal(Operand a, Operand b) {
        return equal(toExpression(a), toExpression(b));
    }

    public static boolean equal(DisplayOperand a, DisplayOperand b) {
        return switch (a) {
            case Identifier x -> b instanceof Identifier y && x.name().equals(y.name());
            case NumberLiteral x -> b instanceof NumberLiteral y && num(x.value(), y.value());
            case StringLiteral x -> b instanceof StringLiteral y && x.value().equals(y.value());
            case FigurativeOperand x -> b instanceof FigurativeOperand y && x.kind() == y.kind();
        };
    }

    public static boolean equal(Condition a, Condition b) {
        return switch (a) {
            case Relational x -> b instanceof Relational y
                    && x.op() == y.op()
                    && equal(x.left(), y.left())
                    && equal(x.right(), y.right());
            case SignCondition x -> b instanceof SignCondition y
                    && x.sign() == y.sign()
                    && x.negated() == y.negated()
                    && equal(x.operand(), y.operand());
            case Not x -> b instanceof Not y && equal(x.inner(), y.inner());
            case And x -> b instanceof And y && equal(x.left(), y.left()) && equal(x.right(), y.right());
            case Or x -> b instanceof Or y && equal(x.left(), y.left()) && equal(x.right(), y.right());
        };
    }

    private static Expression toExpression(Operand o) {
        return switch (o) {
            case Identifier i -> i;
            case NumberLiteral n -> n;
        };
    }

    private static boolean equal(Identifier a, Identifier b) {
        return a.name().equals(b.name());
    }

    private static boolean num(BigDecimal a, BigDecimal b) {
        return a.compareTo(b) == 0;
    }

    private static <T> boolean list(List<? extends T> a, List<? extends T> b, BiPredicate<T, T> eq) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (!eq.test(a.get(i), b.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static <T> boolean optional(Optional<? extends T> a, Optional<? extends T> b, BiPredicate<T, T> eq) {
        if (a.isPresent() != b.isPresent()) {
            return false;
        }
        return a.isEmpty() || eq.test(a.get(), b.get());
    }
}
