package dev.seance.core.translate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import dev.seance.core.TranslationException;
import dev.seance.core.ast.Accept;
import dev.seance.core.ast.AddGiving;
import dev.seance.core.ast.AddTo;
import dev.seance.core.ast.AlphanumericPic;
import dev.seance.core.ast.Compute;
import dev.seance.core.ast.Condition;
import dev.seance.core.ast.Continue;
import dev.seance.core.ast.DataItem;
import dev.seance.core.ast.Display;
import dev.seance.core.ast.DisplayOperand;
import dev.seance.core.ast.DivideByGiving;
import dev.seance.core.ast.DivideInto;
import dev.seance.core.ast.DivideIntoGiving;
import dev.seance.core.ast.Figurative;
import dev.seance.core.ast.FigurativeOperand;
import dev.seance.core.ast.FigurativeValue;
import dev.seance.core.ast.Goback;
import dev.seance.core.ast.Identifier;
import dev.seance.core.ast.If;
import dev.seance.core.ast.Move;
import dev.seance.core.ast.MultiplyBy;
import dev.seance.core.ast.MultiplyGiving;
import dev.seance.core.ast.NumberLiteral;
import dev.seance.core.ast.NumericPic;
import dev.seance.core.ast.NumericValue;
import dev.seance.core.ast.Operand;
import dev.seance.core.ast.Paragraph;
import dev.seance.core.ast.Perform;
import dev.seance.core.ast.PerformOnce;
import dev.seance.core.ast.PerformTimes;
import dev.seance.core.ast.PerformUntil;
import dev.seance.core.ast.PerformVarying;
import dev.seance.core.ast.Program;
import dev.seance.core.ast.RoundTarget;
import dev.seance.core.ast.Statement;
import dev.seance.core.ast.StopRun;
import dev.seance.core.ast.StringLiteral;
import dev.seance.core.ast.StringValue;
import dev.seance.core.ast.SubtractFrom;
import dev.seance.core.ast.SubtractGiving;
import dev.seance.core.ast.TypedPic;
import dev.seance.core.ast.Value;

/**
 * Turns a validated {@link Program} into one readable Java 21 class that behaves like the GnuCOBOL
 * binary. Every store, display, compare and division rule lives in {@code seance-runtime}; the code
 * written here is plain control flow that can be read against the COBOL line by line.
 *
 * <p>One instance translates one program. After a failure, {@link #currentLine()} and
 * {@link #currentColumn()} give the statement that was being translated.
 */
public final class JavaEmitter {

    /** The generated source and the warnings found while writing it. */
    public record Result(String source, List<String> warnings) {
    }

    private JavaNames names;
    private Map<String, DataItem> items;
    private SourceWriter w;
    private ExpressionEmitter expr;
    private List<String> warnings;
    private int currentLine = 1;
    private int currentColumn = 1;
    private final MethodSplitter splitter = new MethodSplitter();
    private final java.util.ArrayDeque<MethodSplitter.Helper> pending = new java.util.ArrayDeque<>();
    private final Map<String, Integer> parts = new HashMap<>();
    private String owner = "";
    private boolean dry;

    public int currentLine() {
        return currentLine;
    }

    public int currentColumn() {
        return currentColumn;
    }

    public Result emit(Program program, JavaNames javaNames) {
        this.names = javaNames;
        this.items = new HashMap<>();
        this.w = new SourceWriter();
        this.warnings = new ArrayList<>();
        this.currentLine = 1;
        this.currentColumn = 1;
        this.pending.clear();
        this.parts.clear();
        this.leafWeights.clear();
        this.owner = "";
        this.dry = false;
        for (DataItem item : program.workingStorage()) {
            index(item);
        }
        this.expr = new ExpressionEmitter(items, names, this::literal);

        w.line("import dev.seance.runtime.*;");
        w.blank();
        w.line("/**");
        w.line(" * Translated from COBOL program " + SourceWriter.comment(program.programId()) + " by Seance.");
        w.line(" */");
        w.open("public final class " + names.className());
        for (DataItem item : program.workingStorage()) {
            field(item);
        }
        w.blank();
        mainMethod();
        w.blank();
        runMethod(program);
        if (!program.leadingStatements().isEmpty()) {
            w.blank();
            w.line("/** Statements before the first paragraph. */");
            w.open("private void " + names.procedureStartMethod() + "()");
            owner = names.procedureStartMethod();
            block(program.leadingStatements());
            w.close();
            flushHelpers();
        }
        for (Paragraph p : program.paragraphs()) {
            w.blank();
            currentLine = Math.max(1, p.line());
            currentColumn = Math.max(1, p.column());
            w.line("// L" + p.line() + ": " + SourceWriter.comment(p.name()) + ".");
            w.open("private void " + names.method(p.name()) + "()");
            owner = names.method(p.name());
            block(p.statements());
            w.close();
            flushHelpers();
        }
        w.close();
        return new Result(w.toString(), List.copyOf(warnings));
    }

    private void index(DataItem item) {
        items.put(item.name(), item);
        item.children().forEach(this::index);
    }

    // ------------------------------------------------------------------ class skeleton

    private void mainMethod() {
        w.open("public static void main(String[] args)");
        w.open("try");
        w.line("new " + names.className() + "().run();");
        w.closeAndOpen("catch (StopRun stop)");
        w.line("// STOP RUN or GOBACK ended the program.");
        w.close();
        w.close();
    }

    private void runMethod(Program program) {
        w.line("/** Runs the paragraphs in source order, as COBOL falls through from one to the next. */");
        w.open("private void run()");
        if (!program.leadingStatements().isEmpty()) {
            w.line(names.procedureStartMethod() + "();");
        }
        for (Paragraph p : program.paragraphs()) {
            w.line(names.method(p.name()) + "();");
        }
        w.close();
    }

    // ------------------------------------------------------------------ data division

    private void field(DataItem item) {
        currentLine = Math.max(1, item.line());
        currentColumn = Math.max(1, item.column());
        if (item.isGroup()) {
            w.line("// L" + item.line() + ": " + String.format("%02d", item.level()) + " "
                    + SourceWriter.comment(item.name()) + " (group)");
            item.children().forEach(this::field);
            return;
        }
        TypedPic pic = item.pic().orElseThrow();
        String comment = "// L" + item.line() + ": " + String.format("%02d", item.level()) + " "
                + SourceWriter.comment(item.name()) + " PIC " + picText(pic)
                + item.value().map(v -> " VALUE " + SourceWriter.comment(valueText(v))).orElse("");
        w.line(comment);
        String type = pic instanceof NumericPic ? "CobolNumeric" : "CobolAlphanumeric";
        w.line("private final " + type + " " + names.field(item.name()) + " = " + initializer(item, pic) + ";");
    }

    private String initializer(DataItem item, TypedPic pic) {
        return switch (pic) {
            case NumericPic n -> numericInitializer(item, n);
            case AlphanumericPic a -> alphanumericInitializer(item, a);
        };
    }

    private String numericInitializer(DataItem item, NumericPic n) {
        String base = n.intDigits() + ", " + n.decDigits() + ", " + n.signed();
        if (item.value().isEmpty() || item.value().get() instanceof FigurativeValue) {
            return "new CobolNumeric(" + base + ")";
        }
        BigDecimal v = ((NumericValue) item.value().get()).value();
        BigDecimal kept = v.setScale(n.decDigits(), RoundingMode.DOWN).remainder(BigDecimal.TEN.pow(n.intDigits()));
        if (!n.signed()) {
            kept = kept.abs();
        }
        if (kept.compareTo(v) != 0) {
            warnings.add("Line " + item.line() + ": VALUE " + v.toPlainString() + " of " + item.name()
                    + " does not fit PIC " + picText(n) + "; GnuCOBOL keeps " + kept.toPlainString());
        }
        return "new CobolNumeric(" + base + ", \"" + v.toPlainString() + "\")";
    }

    private String alphanumericInitializer(DataItem item, AlphanumericPic a) {
        String length = String.valueOf(a.length());
        if (item.value().isEmpty()) {
            return "new CobolAlphanumeric(" + length + ")";
        }
        return switch (item.value().get()) {
            case FigurativeValue f when f.kind() == Figurative.SPACE -> "new CobolAlphanumeric(" + length + ")";
            case FigurativeValue f -> "new CobolAlphanumeric(" + length + ", "
                    + (a.length() <= 40 ? "\"" + "0".repeat(a.length()) + "\"" : "\"0\".repeat(" + length + ")") + ")";
            case StringValue s -> {
                String text = convert(s.value(), item.line());
                if (text.length() > a.length()) {
                    warnings.add("Line " + item.line() + ": VALUE '" + s.value() + "' of " + item.name()
                            + " does not fit PIC " + picText(a) + "; GnuCOBOL keeps '" + text.substring(0, a.length()) + "'");
                }
                yield "new CobolAlphanumeric(" + length + ", " + SourceWriter.javaString(text) + ")";
            }
            case NumericValue nv -> throw new IllegalStateException("numeric VALUE on an alphanumeric item");
        };
    }
    private static String picText(TypedPic pic) {
        return switch (pic) {
            case NumericPic n -> (n.signed() ? "S" : "") + (n.intDigits() > 0 ? "9(" + n.intDigits() + ")" : "")
                    + (n.decDigits() > 0 ? "V9(" + n.decDigits() + ")" : "");
            case AlphanumericPic a -> "X(" + a.length() + ")";
        };
    }

    private static String valueText(Value v) {
        return switch (v) {
            case NumericValue n -> n.value().toPlainString();
            case StringValue s -> "'" + s.value().replace("'", "''") + "'";
            case FigurativeValue f -> f.kind() == Figurative.ZERO ? "ZERO" : "SPACES";
        };
    }

    // ------------------------------------------------------------------ literals

    /** Converts text to the ISO-8859-1 view GnuCOBOL's bytes have: non-ASCII text becomes its UTF-8 bytes. */
    private String convert(String text, int line) {
        if (SourceWriter.isAscii(text)) {
            return text;
        }
        warnings.add("Line " + line + ": a literal contains non-ASCII characters; they are written as their UTF-8 bytes");
        return SourceWriter.utf8AsLatin1(text);
    }

    private String literal(String text) {
        return SourceWriter.javaString(convert(text, currentLine));
    }

    // ------------------------------------------------------------------ statements

    /**
     * Writes a statement list. A list too large for one JVM method is cut into consecutive chunks: the first
     * stays here, each later one becomes a helper method that is called in order (behaviour is unchanged,
     * because generated statements share no locals).
     */
    private void block(List<Statement> statements) {
        if (dry || splitter.fits(statements, this::weight)) {
            for (Statement s : statements) {
                statement(s);
            }
            return;
        }
        List<List<Statement>> chunks = splitter.chunks(statements, this::weight);
        for (int k = 0; k < chunks.size(); k++) {
            if (k == 0) {
                for (Statement s : chunks.get(0)) {
                    statement(s);
                }
            } else {
                int part = parts.merge(owner, 1, Integer::sum) + 1;
                String name = names.freshMethod(owner + "Part" + part);
                w.line(name + "();");
                pending.add(new MethodSplitter.Helper(name, chunks.get(k)));
            }
        }
    }

    private void flushHelpers() {
        while (!pending.isEmpty()) {
            MethodSplitter.Helper helper = pending.removeFirst();
            w.blank();
            w.line("/** Continues " + owner + ", which was too large for one JVM method. */");
            w.open("private void " + helper.name() + "()");
            block(helper.statements());
            w.close();
        }
    }

    /** The estimated size of a statement in generated characters; nested lists count at most one method. */
    private long weight(Statement s) {
        return switch (s) {
            case If i -> 120 + 6L * i.statementText().length() + capped(i.thenBranch()) + capped(i.elseBranch());
            case Perform p when !p.inlineBody().isEmpty() ->
                    160 + 6L * p.statementText().length() + capped(p.inlineBody());
            default -> leafWeight(s);
        };
    }

    private long capped(List<Statement> list) {
        long sum = 0;
        for (Statement s : list) {
            sum += weight(s);
            if (sum >= MethodSplitter.LIMIT) {
                return MethodSplitter.LIMIT;
            }
        }
        return sum;
    }

    private final Map<Statement, Long> leafWeights = new java.util.IdentityHashMap<>();

    /** Renders a statement that has no nested list into a scratch writer and measures it. */
    private long leafWeight(Statement s) {
        Long known = leafWeights.get(s);
        if (known != null) {
            return known;
        }
        SourceWriter saved = w;
        List<String> savedWarnings = warnings;
        int line = currentLine;
        int column = currentColumn;
        boolean savedDry = dry;
        w = new SourceWriter();
        warnings = new ArrayList<>();
        dry = true;
        long size;
        try {
            statement(s);
            size = w.toString().length();
            currentLine = line;
            currentColumn = column;
        } finally {
            // On failure the position stays on the statement that failed, for the error report.
            w = saved;
            warnings = savedWarnings;
            dry = savedDry;
        }
        if (size > MethodSplitter.LIMIT) {
            throw new TranslationException("Statement too large to translate (about " + size
                    + " characters of Java; one method holds at most " + MethodSplitter.LIMIT + "): "
                    + abbreviate(s.statementText()), Math.max(1, s.line()), Math.max(1, s.column()));
        }
        leafWeights.put(s, size);
        return size;
    }

    private static String abbreviate(String text) {
        return text.length() <= 60 ? text : text.substring(0, 57) + "...";
    }

    private void statement(Statement s) {
        currentLine = Math.max(1, s.line());
        currentColumn = Math.max(1, s.column());
        w.line("// L" + s.line() + ": " + SourceWriter.comment(s.statementText()));
        switch (s) {
            case Move m -> move(m);
            case Display d -> display(d);
            case Accept a -> w.line("CobolIO.acceptInto(" + names.field(a.target().name()) + ");");
            case AddTo a -> addTo(a);
            case AddGiving a -> store(a.giving(), sum(a.addends()), false);
            case SubtractFrom sf -> store(sf.target(),
                    field(sf.target()) + ".value().subtract(" + sum(sf.subtrahends()) + ")", false);
            case SubtractGiving sg -> store(sg.giving(),
                    expr.number(sg.minuend()) + ".subtract(" + sum(sg.subtrahends()) + ")", false);
            case MultiplyBy mb -> store(mb.target(),
                    expr.number(mb.multiplier()) + ".multiply(" + field(mb.target()) + ".value())", false);
            case MultiplyGiving mg -> store(mg.giving(),
                    expr.number(mg.a()) + ".multiply(" + expr.number(mg.b()) + ")", false);
            case DivideInto d -> store(d.target(),
                    "CobolMath.divide(" + field(d.target()) + ".value(), " + expr.number(d.divisor()) + ")",
                    !ExpressionEmitter.isNonZeroLiteral(d.divisor()));
            case DivideIntoGiving d -> store(d.giving(),
                    "CobolMath.divide(" + expr.number(d.dividend()) + ", " + expr.number(d.divisor()) + ")",
                    !ExpressionEmitter.isNonZeroLiteral(d.divisor()));
            case DivideByGiving d -> store(d.giving(),
                    "CobolMath.divide(" + expr.number(d.dividend()) + ", " + expr.number(d.divisor()) + ")",
                    !ExpressionEmitter.isNonZeroLiteral(d.divisor()));
            case Compute c -> store(new RoundTarget(c.target().name(), c.rounded()), expr.number(c.expr()),
                    ExpressionEmitter.hasUnsafeDivision(c.expr()));
            case If i -> ifStatement(i);
            case Perform p -> perform(p);
            case StopRun stop -> w.line("StopRun.raise();");
            case Goback g -> w.line("StopRun.raise();");
            case Continue c -> {
                // CONTINUE does nothing: only the comment above is written.
            }
        }
    }

    private String field(RoundTarget t) {
        return names.field(t.name());
    }

    /** {@code target.store(value);}, wrapped in the size-error handler when the value divides by a maybe-zero. */
    private void store(RoundTarget target, String value, boolean guarded) {
        String call = field(target) + (target.rounded() ? ".storeRounded(" : ".store(") + value + ");";
        if (!guarded) {
            w.line(call);
            return;
        }
        w.open("try");
        w.line(call);
        w.closeAndOpen("catch (SizeError ignored)");
        w.line("// Division by zero: " + SourceWriter.comment(target.name()) + " keeps its value, as in GnuCOBOL.");
        w.close();
    }

    /** The sum of sending operands: {@code a.add(b).add(c)}. */
    private String sum(List<Operand> operands) {
        StringBuilder sb = new StringBuilder(expr.number(operands.get(0)));
        for (int k = 1; k < operands.size(); k++) {
            sb.append(".add(").append(expr.number(operands.get(k))).append(')');
        }
        return sb.toString();
    }

    /**
     * {@code ADD a b TO c d}: for each receiving field in order the addends are read again and summed
     * before they are added (probes N6 and N6b), so {@code ADD P TO P Q} adds the new P to Q.
     */
    private void addTo(AddTo a) {
        for (RoundTarget t : a.targets()) {
            store(t, field(t) + ".value().add(" + sum(a.addends()) + ")", false);
        }
    }

    private void move(Move m) {
        for (Identifier target : m.targets()) {
            String t = names.field(target.name());
            boolean numericTarget = items.get(target.name()).pic().orElseThrow() instanceof NumericPic;
            if (numericTarget) {
                w.line(t + ".store(" + moveToNumeric(m.source()) + ");");
            } else {
                w.line(moveToAlphanumeric(t, m.source()));
            }
        }
    }

    private String moveToNumeric(DisplayOperand source) {
        return switch (source) {
            case Identifier id -> names.field(id.name()) + ".value()";
            case NumberLiteral n -> expr.decimal(n.value());
            case FigurativeOperand f when f.kind() == Figurative.ZERO -> "CobolMath.ZERO";
            case FigurativeOperand f -> throw new IllegalStateException("MOVE SPACES to a numeric item");
            case StringLiteral s -> throw new IllegalStateException("MOVE of an alphanumeric literal to a numeric item");
        };
    }

    private String moveToAlphanumeric(String target, DisplayOperand source) {
        return switch (source) {
            case Identifier id -> {
                boolean numeric = items.get(id.name()).pic().orElseThrow() instanceof NumericPic;
                yield target + ".store(" + names.field(id.name()) + (numeric ? ".digits()" : ".value()") + ");";
            }
            case NumberLiteral n -> target + ".store(" + SourceWriter.javaString(n.text().replaceAll("[^0-9]", "")) + ");";
            case StringLiteral s -> target + ".store(" + literal(s.value()) + ");";
            case FigurativeOperand f -> target + (f.kind() == Figurative.ZERO ? ".fill('0');" : ".fill(' ');");
        };
    }

    private void display(Display d) {
        List<String> operands = new ArrayList<>();
        for (DisplayOperand o : d.operands()) {
            operands.add(switch (o) {
                case Identifier id -> names.field(id.name());
                case NumberLiteral n -> SourceWriter.javaString(n.text());
                // GnuCOBOL turns a zero-length literal into a single space (probe N26).
                case StringLiteral s -> literal(s.value().isEmpty() ? " " : s.value());
                case FigurativeOperand f -> f.kind() == Figurative.ZERO ? "\"0\"" : "\" \"";
            });
        }
        w.line("CobolIO." + (d.noAdvancing() ? "displayNoAdvancing" : "display") + "(" + String.join(", ", operands) + ");");
    }

    // ------------------------------------------------------------------ conditions and control flow

    /** A condition as Java text. The Validator has rejected every division by anything but a non-zero literal. */
    private String condition(Condition c) {
        return expr.condition(c);
    }

    private void ifStatement(If i) {
        w.open("if (" + condition(i.condition()) + ")");
        block(i.thenBranch());
        if (!i.elseBranch().isEmpty()) {
            w.closeAndOpen("else");
            block(i.elseBranch());
        }
        w.close();
    }

    private void perform(Perform p) {
        switch (p.kind()) {
            case PerformOnce once -> performBody(p);
            case PerformTimes times -> {
                String counter = names.locals().counter();
                switch (times.count()) {
                    case NumberLiteral n -> {
                        long count = n.value().signum() <= 0 ? 0 : n.value().setScale(0, RoundingMode.DOWN).longValue();
                        String type = count <= Integer.MAX_VALUE ? "int" : "long";
                        String suffix = count <= Integer.MAX_VALUE ? "" : "L";
                        w.open("for (" + type + " " + counter + " = 0; " + counter + " < " + count + suffix + "; "
                                + counter + "++)");
                    }
                    case Identifier id -> {
                        String limit = names.locals().limit(counter);
                        w.open("for (long " + counter + " = 0, " + limit + " = CobolMath.timesCount("
                                + names.field(id.name()) + ".value()); " + counter + " < " + limit + "; " + counter + "++)");
                    }
                }
                performBody(p);
                w.close();
                names.locals().release(counter);
            }
            case PerformUntil until -> {
                w.open("while (!(" + condition(until.until()) + "))");
                performBody(p);
                w.close();
            }
            case PerformVarying v -> {
                String control = names.field(v.control().name());
                w.line(control + ".store(" + expr.number(v.from()) + ");");
                w.open("while (!(" + condition(v.until()) + "))");
                performBody(p);
                w.line(control + ".store(" + control + ".value().add(" + expr.number(v.by()) + "));");
                w.close();
            }
        }
    }

    private void performBody(Perform p) {
        if (p.paragraph().isPresent()) {
            w.line(names.method(p.paragraph().get().name()) + "();");
        } else {
            block(p.inlineBody());
        }
    }
}
