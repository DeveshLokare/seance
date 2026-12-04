package dev.seance.core.samples;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import dev.seance.core.ast.Accept;
import dev.seance.core.ast.AddGiving;
import dev.seance.core.ast.AddTo;
import dev.seance.core.ast.AlphanumericPic;
import dev.seance.core.ast.And;
import dev.seance.core.ast.BinaryOp;
import dev.seance.core.ast.Compute;
import dev.seance.core.ast.Condition;
import dev.seance.core.ast.Continue;
import dev.seance.core.ast.DataItem;
import dev.seance.core.ast.Display;
import dev.seance.core.ast.DivideByGiving;
import dev.seance.core.ast.DivideInto;
import dev.seance.core.ast.DivideIntoGiving;
import dev.seance.core.ast.Expression;
import dev.seance.core.ast.FigurativeValue;
import dev.seance.core.ast.Goback;
import dev.seance.core.ast.If;
import dev.seance.core.ast.Move;
import dev.seance.core.ast.MultiplyBy;
import dev.seance.core.ast.MultiplyGiving;
import dev.seance.core.ast.Not;
import dev.seance.core.ast.NumericPic;
import dev.seance.core.ast.NumericValue;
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
import dev.seance.core.ast.StringValue;
import dev.seance.core.ast.SubtractFrom;
import dev.seance.core.ast.SubtractGiving;
import dev.seance.core.ast.TypedPic;
import dev.seance.core.ast.UnaryMinus;
import dev.seance.core.lexer.Lexer;
import dev.seance.core.lexer.Token;
import dev.seance.core.lexer.TokenType;
import dev.seance.core.parser.FrontEnd;
import dev.seance.core.source.SourceNormalizer;

/** Req 3.11, 3.12, 3.16: the sample suite, taken together, exercises the whole Supported_Subset. */
class SampleCoverageTest {

    private static final Set<String> found = new TreeSet<>();
    private static final List<Program> programs = new ArrayList<>();

    @BeforeAll
    static void scan() {
        for (Path file : SampleFiles.cblFiles()) {
            String source = SampleFiles.read(file);
            Program p = new FrontEnd().parse(source);
            programs.add(p);
            walkData(p.workingStorage(), false);
            p.leadingStatements().forEach(SampleCoverageTest::walk);
            for (Paragraph para : p.paragraphs()) {
                para.statements().forEach(SampleCoverageTest::walk);
            }
            scanTokens(new Lexer().tokenize(new SourceNormalizer().normalize(source)));
        }
    }

    // ------------------------------------------------------------------ AST walk

    private static void walk(Statement s) {
        switch (s) {
            case Move m -> found.add("MOVE");
            case AddTo a -> {
                found.add("ADD TO");
                a.targets().forEach(SampleCoverageTest::rounded);
            }
            case AddGiving a -> {
                found.add("ADD GIVING");
                rounded(a.giving());
            }
            case SubtractFrom x -> {
                found.add("SUBTRACT FROM");
                rounded(x.target());
            }
            case SubtractGiving x -> {
                found.add("SUBTRACT GIVING");
                rounded(x.giving());
            }
            case MultiplyBy x -> {
                found.add("MULTIPLY BY");
                rounded(x.target());
            }
            case MultiplyGiving x -> {
                found.add("MULTIPLY GIVING");
                rounded(x.giving());
            }
            case DivideInto x -> {
                found.add("DIVIDE INTO");
                rounded(x.target());
            }
            case DivideIntoGiving x -> {
                found.add("DIVIDE INTO GIVING");
                rounded(x.giving());
            }
            case DivideByGiving x -> {
                found.add("DIVIDE BY GIVING");
                rounded(x.giving());
            }
            case Compute x -> {
                found.add("COMPUTE");
                if (x.rounded()) {
                    found.add("ROUNDED");
                }
                walk(x.expr());
            }
            case If x -> {
                found.add("IF");
                if (!x.elseBranch().isEmpty()) {
                    found.add("IF ELSE");
                }
                walk(x.condition());
                x.thenBranch().forEach(SampleCoverageTest::walk);
                x.elseBranch().forEach(SampleCoverageTest::walk);
            }
            case Perform x -> {
                String prefix = x.isInline() ? "INLINE PERFORM " : "PERFORM ";
                switch (x.kind()) {
                    case PerformOnce k -> found.add(prefix + "ONCE");
                    case PerformTimes k -> found.add(prefix + "TIMES");
                    case PerformUntil k -> {
                        found.add(prefix + "UNTIL");
                        walk(k.until());
                    }
                    case PerformVarying k -> {
                        found.add(prefix + "VARYING");
                        walk(k.until());
                    }
                }
                x.inlineBody().forEach(SampleCoverageTest::walk);
            }
            case Display x -> found.add(x.noAdvancing() ? "DISPLAY NO ADVANCING" : "DISPLAY");
            case Accept x -> found.add("ACCEPT");
            case StopRun x -> found.add("STOP RUN");
            case Goback x -> found.add("GOBACK");
            case Continue x -> found.add("CONTINUE");
        }
    }

    private static void rounded(RoundTarget t) {
        if (t.rounded()) {
            found.add("ROUNDED");
        }
    }

    private static void walk(Condition c) {
        switch (c) {
            case Relational r -> {
                found.add("RELATIONAL " + r.op());
                walk(r.left());
                walk(r.right());
            }
            case SignCondition s -> found.add("SIGN " + s.sign());
            case Not n -> {
                found.add("NOT");
                walk(n.inner());
            }
            case And a -> {
                found.add("AND");
                walk(a.left());
                walk(a.right());
            }
            case Or o -> {
                found.add("OR");
                walk(o.left());
                walk(o.right());
            }
        }
    }

    private static void walk(Expression e) {
        if (e instanceof BinaryOp b) {
            found.add("EXPR " + b.op());
            walk(b.left());
            walk(b.right());
        } else if (e instanceof UnaryMinus u) {
            walk(u.operand());
        }
    }

    private static void walkData(List<DataItem> items, boolean nested) {
        for (DataItem d : items) {
            if (d.level() == 77) {
                found.add("LEVEL 77");
            }
            if (d.isGroup() && !d.children().isEmpty()) {
                found.add("GROUP ITEM");
            }
            d.pic().ifPresent(SampleCoverageTest::pic);
            d.value().ifPresent(v -> {
                switch (v) {
                    case NumericValue n -> found.add("VALUE NUMERIC");
                    case StringValue s -> found.add("VALUE ALPHANUMERIC");
                    case FigurativeValue f -> found.add("VALUE " + f.kind());
                }
            });
            walkData(d.children(), true);
        }
    }

    private static void pic(TypedPic pic) {
        switch (pic) {
            case NumericPic n -> {
                if (n.signed()) {
                    found.add("SIGNED ITEM");
                }
                if (n.decDigits() > 0) {
                    found.add("DECIMAL ITEM");
                }
            }
            case AlphanumericPic a -> found.add("ALPHANUMERIC ITEM");
        }
    }

    // ------------------------------------------------------------------ token scan (forms the AST cannot tell apart)

    private static void scanTokens(List<Token> tokens) {
        int procStart = 0;
        for (int i = 0; i + 1 < tokens.size(); i++) {
            if (tokens.get(i).isWord("PROCEDURE") && tokens.get(i + 1).isWord("DIVISION")) {
                procStart = i;
            }
        }
        int ifs = 0;
        int endIfs = 0;
        for (int i = procStart; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.isWord("IF")) {
                ifs++;
            } else if (t.isWord("END-IF")) {
                endIfs++;
                found.add("END-IF");
            } else if (t.type() == TokenType.PERIOD) {
                if (ifs > endIfs) {
                    found.add("IF CLOSED BY PERIOD");
                }
                ifs = 0;
                endIfs = 0;
            }
            if (t.type() == TokenType.WORD) {
                switch (t.text()) {
                    case "EQUAL", "GREATER", "LESS" -> found.add("LONG " + t.text());
                    case "NOT" -> {
                        if (tokens.get(i + 1).isOperator("=")) {
                            found.add("SYMBOLIC NOT =");
                        }
                    }
                    default -> {
                    }
                }
            }
            if (t.type() == TokenType.OPERATOR && Set.of("=", ">", "<", ">=", "<=").contains(t.text())
                    && !isComputeEquals(tokens, i)) {
                found.add("SYMBOLIC " + t.text());
            }
            if (t.isOperator("(") && parenthesisedCondition(tokens, i)) {
                found.add("PARENTHESIZED CONDITION");
            }
        }
        // VALUE spellings (ZERO / ZEROS / ZEROES, SPACE / SPACES) in the data division.
        for (int i = 1; i < procStart; i++) {
            Token t = tokens.get(i);
            if (tokens.get(i - 1).isWord("VALUE") && t.type() == TokenType.WORD) {
                found.add("VALUE SPELLED " + t.text());
            }
        }
    }

    private static boolean isComputeEquals(List<Token> tokens, int i) {
        // COMPUTE X [ROUNDED] = ...
        Token prev = tokens.get(i - 1);
        int k = prev.isWord("ROUNDED") ? i - 3 : i - 2;
        return k >= 0 && tokens.get(k).isWord("COMPUTE");
    }

    private static boolean parenthesisedCondition(List<Token> tokens, int open) {
        int depth = 0;
        for (int k = open; k < tokens.size(); k++) {
            Token t = tokens.get(k);
            if (t.isOperator("(")) {
                depth++;
            } else if (t.isOperator(")")) {
                if (--depth == 0) {
                    return false;
                }
            } else if (t.type() == TokenType.OPERATOR && Set.of("=", ">", "<", ">=", "<=").contains(t.text())
                    || t.isWord("AND") || t.isWord("OR") || t.isWord("NOT")) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ assertions

    private static void assertCovers(String... forms) {
        Set<String> missing = new LinkedHashSet<>();
        for (String f : forms) {
            if (!found.contains(f)) {
                missing.add(f);
            }
        }
        assertThat(missing).as("forms missing from the sample suite (found: %s)", found).isEmpty();
    }

    @Test
    void requiredSamplesExistWithDescriptions() throws Exception {
        List<String> names = SampleFiles.cblFiles().stream().map(SampleFiles::baseName).toList();
        assertThat(names).containsAll(SampleFiles.REQUIRED);
        for (Path cbl : SampleFiles.cblFiles()) {
            String name = SampleFiles.baseName(cbl);
            assertThat(name).as("kebab-case file name").matches("[a-z0-9]+(-[a-z0-9]+)*");
            Path md = cbl.resolveSibling(name + ".md");
            assertThat(md).as("description for " + name).exists();
            List<String> lines = Files.readAllLines(md).stream().filter(l -> !l.isBlank()).toList();
            assertThat(lines).as(md + " needs a title line and a one-line description").hasSizeGreaterThanOrEqualTo(2);
            assertThat(lines.get(0)).startsWith("# ");
            assertThat(lines.get(1)).doesNotStartWith("#");
        }
    }

    @Test
    void everyStatementFormIsCovered() {
        assertCovers("MOVE", "ADD TO", "ADD GIVING", "SUBTRACT FROM", "SUBTRACT GIVING", "MULTIPLY BY",
                "MULTIPLY GIVING", "DIVIDE INTO", "DIVIDE INTO GIVING", "DIVIDE BY GIVING", "COMPUTE", "ROUNDED",
                "IF", "IF ELSE", "END-IF", "IF CLOSED BY PERIOD",
                "DISPLAY", "DISPLAY NO ADVANCING", "ACCEPT", "STOP RUN", "GOBACK", "CONTINUE");
    }

    @Test
    void everyPerformVariantIsCovered() {
        assertCovers("PERFORM ONCE", "PERFORM TIMES", "PERFORM UNTIL", "PERFORM VARYING",
                "INLINE PERFORM TIMES", "INLINE PERFORM UNTIL", "INLINE PERFORM VARYING");
    }

    @Test
    void everyConditionFormIsCovered() {
        assertCovers("RELATIONAL EQ", "RELATIONAL NE", "RELATIONAL GT", "RELATIONAL LT", "RELATIONAL GE",
                "RELATIONAL LE", "SYMBOLIC =", "SYMBOLIC >", "SYMBOLIC <", "SYMBOLIC >=", "SYMBOLIC <=",
                "SYMBOLIC NOT =", "LONG EQUAL", "LONG GREATER", "LONG LESS",
                "AND", "OR", "NOT", "PARENTHESIZED CONDITION", "SIGN POSITIVE", "SIGN NEGATIVE", "SIGN ZERO");
    }

    @Test
    void everyDataFormIsCovered() {
        assertCovers("LEVEL 77", "GROUP ITEM", "SIGNED ITEM", "DECIMAL ITEM", "ALPHANUMERIC ITEM",
                "VALUE NUMERIC", "VALUE ALPHANUMERIC", "VALUE ZERO", "VALUE SPACE",
                "VALUE SPELLED ZERO", "VALUE SPELLED ZEROS", "VALUE SPELLED ZEROES",
                "VALUE SPELLED SPACE", "VALUE SPELLED SPACES");
    }

    @Test
    void everySampleAcceptsAtLeastOneNumericItem() {
        for (Program p : programs) {
            Set<String> numeric = new TreeSet<>();
            collectNumeric(p.workingStorage(), numeric);
            List<Statement> all = new ArrayList<>(p.leadingStatements());
            p.paragraphs().forEach(para -> all.addAll(para.statements()));
            assertThat(all).as(p.programId() + " must ACCEPT a numeric item")
                    .anySatisfy(s -> assertThat(s).isInstanceOfSatisfying(Accept.class,
                            a -> assertThat(numeric).contains(a.target().name())));
        }
    }

    private static void collectNumeric(List<DataItem> items, Set<String> out) {
        for (DataItem d : items) {
            if (d.pic().filter(NumericPic.class::isInstance).isPresent()) {
                out.add(d.name());
            }
            collectNumeric(d.children(), out);
        }
    }

    @Test
    void namedSamplesHaveTheirRequiredFeatures() throws Exception {
        String compound = Files.readString(samplesDir().resolve("compound-interest.cbl"));
        assertThat(compound).contains("MULTIPLY WS-GROWTH BY WS-FACTOR").contains("TIMES");
        String payroll = Files.readString(samplesDir().resolve("payroll.cbl"));
        assertThat(payroll).contains("ELSE");
        String grade = Files.readString(samplesDir().resolve("grade-calculator.cbl"));
        assertThat(grade).contains("DISPLAY 'GRADE:   ' WS-GRADE");
        String savings = Files.readString(samplesDir().resolve("savings-goal.cbl"));
        assertThat(savings).contains("UNTIL");
        String tax = Files.readString(samplesDir().resolve("tax-calculator.cbl"));
        assertThat(tax).contains("ROUNDED");
    }

    private static Path samplesDir() {
        return dev.seance.core.RepoPaths.samples();
    }
}
