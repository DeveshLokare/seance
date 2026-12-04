package dev.seance.core.semantic;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.seance.core.ParseException;
import dev.seance.core.SeanceException;
import dev.seance.core.UnsupportedFeatureException;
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
import dev.seance.core.ast.PerformOnce;
import dev.seance.core.ast.PerformTimes;
import dev.seance.core.ast.PerformUntil;
import dev.seance.core.ast.PerformVarying;
import dev.seance.core.ast.Program;
import dev.seance.core.ast.Relational;
import dev.seance.core.ast.RoundTarget;
import dev.seance.core.ast.SignCondition;
import dev.seance.core.ast.Statement;
import dev.seance.core.ast.StopRun;
import dev.seance.core.ast.StringLiteral;
import dev.seance.core.ast.StringValue;
import dev.seance.core.ast.SubtractFrom;
import dev.seance.core.ast.SubtractGiving;
import dev.seance.core.ast.UnaryMinus;

/**
 * Semantic checks of Req 17. Walks the program in source order (data division, leading statements,
 * paragraphs) and then checks the PERFORM graph for cycles. Returns the same Program instance on
 * success.
 */
public final class Validator {

    public Program validate(Program program) {
        Run run = new Run();
        try {
            return run.validate(program);
        } catch (SeanceException e) {
            throw e;
        } catch (RuntimeException | Error e) {
            throw internalError(e, run.line, run.column);
        }
    }

    /** The checks without the exception boundary; used by robustness tests to detect internal bugs. */
    Program validateUnguarded(Program program) {
        return new Run().validate(program);
    }

    static ParseException internalError(Throwable cause, int line, int column) {
        return new ParseException("Internal error while validating the program (" + cause.getClass().getSimpleName()
                + "); please report this source", Math.max(1, line), Math.max(1, column), cause);
    }

    /** Operand kinds for type checks. */
    private enum Kind { NUMERIC, ALPHANUMERIC, ZERO }

    static final String DIVISION_IN_CONDITION = "Division by a variable, an expression or zero inside a condition is not supported, because"
            + " GnuCOBOL's divide-by-zero behaviour in conditions is inconsistent. Compute the value into a field"
            + " first (COMPUTE WS-TEMP = A / B) and compare that field instead.";

    private static final class Run {
        private SymbolTable symbols;
        /** Position of the statement being checked, for the exception boundary. */
        int line = 1;
        int column = 1;

        Program validate(Program program) {
            symbols = new SymbolTable(program);
            for (DataItem item : program.workingStorage()) {
                checkValue(item);
            }
            for (Statement s : program.leadingStatements()) {
                statement(s);
            }
            for (Paragraph p : program.paragraphs()) {
                for (Statement s : p.statements()) {
                    statement(s);
                }
            }
            checkPerformCycles(program);
            return program;
        }

        // ---------------------------------------------------------------- data

        private void checkValue(DataItem item) {
            if (item.value().isPresent() && item.pic().isPresent()) {
                boolean numeric = item.pic().get() instanceof NumericPic;
                if (item.pic().get() instanceof NumericPic pic && !pic.signed()
                        && item.value().get() instanceof NumericValue nv && nv.value().signum() < 0) {
                    // cobc: "data item not signed" (probe N17)
                    throw new ParseException("Data item " + item.name() + " is not signed, so it cannot have the"
                            + " negative VALUE " + nv.value().toPlainString(),
                            pos(item.valueLine()), pos(item.valueColumn()));
                }
                boolean mismatch = switch (item.value().get()) {
                    case NumericValue v -> !numeric;
                    case StringValue v -> numeric;
                    case FigurativeValue v -> numeric && v.kind() == Figurative.SPACE;
                };
                if (mismatch) {
                    String what = numeric ? "an alphanumeric VALUE" : "a numeric VALUE";
                    throw new ParseException("Data item " + item.name() + " has " + what + " that does not match its PIC",
                            pos(item.valueLine()), pos(item.valueColumn()));
                }
            }
            for (DataItem child : item.children()) {
                checkValue(child);
            }
        }

        // ---------------------------------------------------------------- statements

        private void statement(Statement s) {
            line = pos(s.line());
            column = pos(s.column());
            switch (s) {
                case Move m -> move(m);
                case AddTo a -> {
                    a.addends().forEach(this::numericOperand);
                    a.targets().forEach(this::numericTarget);
                }
                case AddGiving a -> {
                    a.addends().forEach(this::numericOperand);
                    numericTarget(a.giving());
                }
                case SubtractFrom x -> {
                    x.subtrahends().forEach(this::numericOperand);
                    numericTarget(x.target());
                }
                case SubtractGiving x -> {
                    x.subtrahends().forEach(this::numericOperand);
                    numericOperand(x.minuend());
                    numericTarget(x.giving());
                }
                case MultiplyBy x -> {
                    numericOperand(x.multiplier());
                    numericTarget(x.target());
                }
                case MultiplyGiving x -> {
                    numericOperand(x.a());
                    numericOperand(x.b());
                    numericTarget(x.giving());
                }
                case DivideInto x -> {
                    numericOperand(x.divisor());
                    numericTarget(x.target());
                }
                case DivideIntoGiving x -> {
                    numericOperand(x.divisor());
                    numericOperand(x.dividend());
                    numericTarget(x.giving());
                }
                case DivideByGiving x -> {
                    numericOperand(x.dividend());
                    numericOperand(x.divisor());
                    numericTarget(x.giving());
                }
                case Compute x -> {
                    numericItem(x.target(), "COMPUTE");
                    arithmetic(x.expr());
                }
                case If x -> {
                    condition(x.condition());
                    x.thenBranch().forEach(this::statement);
                    x.elseBranch().forEach(this::statement);
                }
                case Perform x -> perform(x);
                case Display x -> x.operands().forEach(this::displayOperand);
                case Accept x -> elementary(x.target(), "ACCEPT");
                case StopRun x -> {
                }
                case Goback x -> {
                }
                case Continue x -> {
                }
            }
        }

        private void move(Move m) {
            Kind source = switch (m.source()) {
                case Identifier id -> kindOf(elementary(id, "MOVE"));
                case NumberLiteral n -> Kind.NUMERIC;
                case StringLiteral s -> Kind.ALPHANUMERIC;
                case FigurativeOperand f -> f.kind() == Figurative.ZERO ? Kind.ZERO : Kind.ALPHANUMERIC;
            };
            for (Identifier target : m.targets()) {
                DataItem t = elementary(target, "MOVE");
                boolean targetNumeric = t.pic().get() instanceof NumericPic;
                if (targetNumeric && source == Kind.ALPHANUMERIC) {
                    throw new UnsupportedFeatureException("Alphanumeric-to-numeric MOVE into " + t.name()
                            + " is not supported (use ACCEPT to read numbers)", line(m), column(m));
                }
                if (!targetNumeric && source == Kind.NUMERIC && !movableToAlphanumeric(m.source())) {
                    throw new UnsupportedFeatureException("Numeric-to-alphanumeric MOVE into " + t.name()
                            + " is only supported from an unsigned integer item or literal", line(m), column(m));
                }
            }
        }

        private boolean movableToAlphanumeric(DisplayOperand source) {
            return switch (source) {
                case Identifier id -> {
                    NumericPic pic = (NumericPic) symbols.dataItem(id.name()).orElseThrow().pic().orElseThrow();
                    yield !pic.signed() && pic.decDigits() == 0;
                }
                case NumberLiteral n -> n.value().signum() >= 0 && n.value().scale() <= 0
                        && !n.text().startsWith("+") && !n.text().startsWith("-");
                default -> true;
            };
        }

        private void perform(Perform p) {
            p.paragraph().ifPresent(target -> {
                if (!symbols.isParagraph(target.name())) {
                    throw new ParseException("PERFORM names unknown paragraph " + target.name(),
                            pos(target.line()), pos(target.column()));
                }
            });
            switch (p.kind()) {
                case PerformOnce k -> {
                }
                case PerformTimes k -> {
                    numericOperand(k.count());
                    integerCount(k.count());
                }
                case PerformUntil k -> condition(k.until());
                case PerformVarying k -> {
                    numericItem(k.control(), "PERFORM VARYING");
                    numericOperand(k.from());
                    numericOperand(k.by());
                    condition(k.until());
                }
            }
            p.inlineBody().forEach(this::statement);
        }

        private void displayOperand(DisplayOperand o) {
            if (o instanceof Identifier id) {
                elementary(id, "DISPLAY");
            }
        }

        // ---------------------------------------------------------------- expressions and conditions

        /** An operand of arithmetic: must be numeric. */
        private void arithmetic(Expression e) {
            switch (e) {
                case NumberLiteral n -> {
                }
                case Identifier id -> numericItem(id, "arithmetic");
                case UnaryMinus u -> arithmetic(u.operand());
                case BinaryOp b -> {
                    arithmetic(b.left());
                    if (b.op() == BinOp.POW && !isNonNegativeIntegerLiteral(b.right())) {
                        Identifier at = leftmost(b.right());
                        throw new UnsupportedFeatureException(
                                "The exponent of ** must be a non-negative integer literal", pos(at.line()), pos(at.column()));
                    }
                    arithmetic(b.right());
                }
                case StringLiteral s -> throw new ParseException("Alphanumeric literal '" + s.value()
                        + "' cannot be used in arithmetic", pos(s.line()), pos(s.column()));
                case FigurativeOperand f -> {
                    if (f.kind() == Figurative.SPACE) {
                        throw new ParseException("SPACES cannot be used in arithmetic", pos(f.line()), pos(f.column()));
                    }
                }
            }
        }

        private static boolean isNonNegativeIntegerLiteral(Expression e) {
            if (!(e instanceof NumberLiteral n)) {
                return false;
            }
            BigDecimal v = n.value();
            return v.signum() >= 0 && (v.signum() == 0 || v.stripTrailingZeros().scale() <= 0);
        }

        private void condition(Condition c) {
            switch (c) {
                case Relational r -> {
                    rejectDivision(r.left());
                    rejectDivision(r.right());
                    Kind left = comparand(r.left());
                    Kind right = comparand(r.right());
                    if (left == Kind.NUMERIC && right == Kind.ALPHANUMERIC
                            || left == Kind.ALPHANUMERIC && right == Kind.NUMERIC) {
                        Identifier at = leftmost(r.left());
                        throw new UnsupportedFeatureException(
                                "Comparing an alphanumeric operand with a numeric operand is not supported",
                                pos(at.line()), pos(at.column()));
                    }
                }
                case SignCondition s -> {
                    rejectDivision(s.operand());
                    if (comparand(s.operand()) == Kind.ALPHANUMERIC) {
                        Identifier at = leftmost(s.operand());
                        throw new UnsupportedFeatureException(
                                "A sign condition (" + s.sign() + ") on an alphanumeric operand is not supported",
                                pos(at.line()), pos(at.column()));
                    }
                }
                case Not n -> condition(n.inner());
                case And a -> {
                    condition(a.left());
                    condition(a.right());
                }
                case Or o -> {
                    condition(o.left());
                    condition(o.right());
                }
            }
        }

        /**
         * A division inside a condition is allowed only by a single non-zero numeric literal. GnuCOBOL gives no
         * consistent result for a zero divisor there (probes N20 to N20d), so anything else is rejected. The
         * check is purely syntactic: expressions are not folded, and the AST keeps no position for the "/"
         * itself, so the error points at the divisor.
         */
        private void rejectDivision(Expression e) {
            switch (e) {
                case BinaryOp b -> {
                    if (b.op() == BinOp.DIV && !(b.right() instanceof NumberLiteral n && n.value().signum() != 0)) {
                        Identifier at = leftmost(b.right());
                        boolean synthetic = at.line() == 0;
                        throw new UnsupportedFeatureException(DIVISION_IN_CONDITION,
                                pos(synthetic ? line : at.line()), pos(synthetic ? column : at.column()));
                    }
                    rejectDivision(b.left());
                    rejectDivision(b.right());
                }
                case UnaryMinus u -> rejectDivision(u.operand());
                default -> {
                }
            }
        }

        /** The kind of one side of a comparison. Arithmetic sub-expressions are numeric and checked as such. */
        private Kind comparand(Expression e) {
            return switch (e) {
                case Identifier id -> kindOf(elementary(id, "a condition"));
                case NumberLiteral n -> Kind.NUMERIC;
                case StringLiteral s -> Kind.ALPHANUMERIC;
                case FigurativeOperand f -> f.kind() == Figurative.ZERO ? Kind.ZERO : Kind.ALPHANUMERIC;
                case UnaryMinus u -> {
                    arithmetic(u);
                    yield Kind.NUMERIC;
                }
                case BinaryOp b -> {
                    arithmetic(b);
                    yield Kind.NUMERIC;
                }
            };
        }

        /** Leftmost leaf of an expression, as a positioned identifier, for error locations. */
        private static Identifier leftmost(Expression e) {
            return switch (e) {
                case Identifier id -> id;
                case NumberLiteral n -> new Identifier(n.value().toPlainString(), n.line(), n.column());
                case StringLiteral s -> new Identifier(s.value(), s.line(), s.column());
                case FigurativeOperand f -> new Identifier(f.kind().name(), f.line(), f.column());
                case UnaryMinus u -> leftmost(u.operand());
                case BinaryOp b -> leftmost(b.left());
            };
        }

        // ---------------------------------------------------------------- references

        /** GnuCOBOL rejects a PERFORM TIMES count that is not an integer (probes N12b, N12c). */
        private void integerCount(Operand count) {
            boolean integer = switch (count) {
                case Identifier id -> symbols.dataItem(id.name()).orElseThrow().pic().orElseThrow()
                        instanceof NumericPic pic && pic.decDigits() == 0;
                case NumberLiteral n -> n.value().scale() <= 0;
            };
            if (!integer) {
                int at = count instanceof Identifier id ? id.line() : ((NumberLiteral) count).line();
                int col = count instanceof Identifier id ? id.column() : ((NumberLiteral) count).column();
                String shown = count instanceof Identifier id ? id.name() : ((NumberLiteral) count).text();
                throw new ParseException("PERFORM ... TIMES needs an integer count, but " + shown
                        + " has decimal digits", pos(at), pos(col));
            }
        }

        private void numericOperand(Operand o) {
            if (o instanceof Identifier id) {
                numericItem(id, "arithmetic");
            }
        }

        private void numericTarget(RoundTarget t) {
            numericItem(new Identifier(t.name(), t.line(), t.column()), "arithmetic");
        }

        private DataItem numericItem(Identifier id, String context) {
            DataItem item = elementary(id, context);
            if (!(item.pic().get() instanceof NumericPic)) {
                throw new ParseException("Alphanumeric item " + id.name() + " cannot be used in " + context
                        + " (a numeric item is required)", pos(id.line()), pos(id.column()));
            }
            return item;
        }

        /** Resolves a data reference that must be an elementary item. */
        private DataItem elementary(Identifier id, String context) {
            DataItem item = symbols.dataItem(id.name()).orElseThrow(() -> new ParseException(
                    "Unknown identifier " + id.name() + " (not declared in WORKING-STORAGE)",
                    pos(id.line()), pos(id.column())));
            if (item.isGroup()) {
                throw new UnsupportedFeatureException("Group item " + id.name() + " cannot be used in " + context
                        + "; only elementary items are supported", pos(id.line()), pos(id.column()));
            }
            return item;
        }

        private static Kind kindOf(DataItem item) {
            return item.pic().get() instanceof AlphanumericPic ? Kind.ALPHANUMERIC : Kind.NUMERIC;
        }

        // ---------------------------------------------------------------- PERFORM cycles

        private record Edge(String target, Perform perform) {
        }

        private void checkPerformCycles(Program program) {
            Map<String, List<Edge>> graph = new LinkedHashMap<>();
            for (Paragraph p : program.paragraphs()) {
                List<Edge> edges = new ArrayList<>();
                collectPerforms(p.statements(), edges);
                graph.put(p.name(), edges);
            }
            Set<String> done = new HashSet<>();
            for (String start : graph.keySet()) {
                if (!done.contains(start)) {
                    dfs(start, graph, done);
                }
            }
        }

        /** Iterative depth-first search; a back edge to a paragraph on the current path closes a cycle. */
        private void dfs(String start, Map<String, List<Edge>> graph, Set<String> done) {
            Deque<String> path = new ArrayDeque<>();
            Deque<Integer> nextEdge = new ArrayDeque<>();
            Map<String, Boolean> onPath = new HashMap<>();
            path.push(start);
            nextEdge.push(0);
            onPath.put(start, true);
            while (!path.isEmpty()) {
                String node = path.peek();
                int i = nextEdge.pop();
                List<Edge> edges = graph.getOrDefault(node, List.of());
                if (i >= edges.size()) {
                    path.pop();
                    onPath.remove(node);
                    done.add(node);
                    continue;
                }
                nextEdge.push(i + 1);
                Edge e = edges.get(i);
                if (onPath.containsKey(e.target())) {
                    List<String> cycle = new ArrayList<>();
                    List<String> ordered = new ArrayList<>(path);
                    java.util.Collections.reverse(ordered);
                    cycle.addAll(ordered.subList(ordered.indexOf(e.target()), ordered.size()));
                    cycle.add(e.target());
                    throw new UnsupportedFeatureException("Recursive PERFORM is not supported: "
                            + String.join(" -> ", cycle), pos(e.perform().line()), pos(e.perform().column()));
                }
                if (!done.contains(e.target())) {
                    path.push(e.target());
                    nextEdge.push(0);
                    onPath.put(e.target(), true);
                }
            }
        }

        private static void collectPerforms(List<Statement> statements, List<Edge> out) {
            for (Statement s : statements) {
                switch (s) {
                    case Perform p -> {
                        p.paragraph().ifPresent(target -> out.add(new Edge(target.name(), p)));
                        collectPerforms(p.inlineBody(), out);
                    }
                    case If i -> {
                        collectPerforms(i.thenBranch(), out);
                        collectPerforms(i.elseBranch(), out);
                    }
                    default -> {
                    }
                }
            }
        }

        private static int line(Statement s) {
            return pos(s.line());
        }

        private static int column(Statement s) {
            return pos(s.column());
        }

        private static int pos(int value) {
            return Math.max(1, value);
        }
    }
}
