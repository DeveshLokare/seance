package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.RepoPaths;
import dev.seance.core.ast.Accept;
import dev.seance.core.ast.AlphanumericPic;
import dev.seance.core.ast.And;
import dev.seance.core.ast.BinOp;
import dev.seance.core.ast.BinaryOp;
import dev.seance.core.ast.Compute;
import dev.seance.core.ast.Condition;
import dev.seance.core.ast.DataItem;
import dev.seance.core.ast.DivideByGiving;
import dev.seance.core.ast.DivideInto;
import dev.seance.core.ast.DivideIntoGiving;
import dev.seance.core.ast.Expression;
import dev.seance.core.ast.Identifier;
import dev.seance.core.ast.If;
import dev.seance.core.ast.Not;
import dev.seance.core.ast.NumericPic;
import dev.seance.core.ast.Or;
import dev.seance.core.ast.Paragraph;
import dev.seance.core.ast.Perform;
import dev.seance.core.ast.PerformUntil;
import dev.seance.core.ast.PerformVarying;
import dev.seance.core.ast.Program;
import dev.seance.core.ast.Relational;
import dev.seance.core.ast.SignCondition;
import dev.seance.core.ast.Statement;
import dev.seance.core.ast.TypedPic;
import dev.seance.core.ast.UnaryMinus;
import dev.seance.core.gen.ProgramArbitraries;
import dev.seance.core.parser.FrontEnd;
import dev.seance.core.semantic.Validator;
import dev.seance.runtime.CobolIO;
import dev.seance.runtime.CobolNumeric;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;

/** Feature: equivalence-checker. Properties of the Input_Schema and of the generated Test_Inputs. */
class InputGeneratorProperties {

    @Provide
    Arbitrary<Program> programs() {
        return ProgramArbitraries.arbitraryProgram();
    }

    // ---- a reference walk, written independently of SchemaBuilder ----

    private record RefAccept(String name, int line, boolean inInlineLoop) {
    }

    /** Statements nested directly inside a statement, in source order. */
    private static List<Statement> children(Statement s) {
        List<Statement> out = new ArrayList<>();
        if (s instanceof If i) {
            out.addAll(i.thenBranch());
            out.addAll(i.elseBranch());
        } else if (s instanceof Perform p) {
            out.addAll(p.inlineBody());
        }
        return out;
    }

    private static void collect(List<Statement> statements, boolean inInline, List<RefAccept> out, Set<String> performed,
                                Set<String> divisors) {
        for (Statement s : statements) {
            switch (s) {
                case Accept a -> out.add(new RefAccept(a.target().name(), a.line(), inInline));
                case Perform p -> p.paragraph().ifPresent(id -> performed.add(id.name()));
                default -> { }
            }
            divisorsOf(s, divisors);
            collect(children(s), inInline || (s instanceof Perform p && p.isInline()), out, performed, divisors);
        }
    }

    private static void divisorsOf(Statement s, Set<String> divisors) {
        switch (s) {
            case DivideInto d -> names(d.divisor(), divisors);
            case DivideIntoGiving d -> names(d.divisor(), divisors);
            case DivideByGiving d -> names(d.divisor(), divisors);
            case Compute c -> inExpression(c.expr(), divisors);
            case If i -> inCondition(i.condition(), divisors);
            case Perform p -> {
                if (p.kind() instanceof PerformUntil u) {
                    inCondition(u.until(), divisors);
                } else if (p.kind() instanceof PerformVarying v) {
                    inCondition(v.until(), divisors);
                }
            }
            default -> { }
        }
    }

    private static void names(Object operand, Set<String> into) {
        if (operand instanceof Identifier id) {
            into.add(id.name());
        }
    }

    private static void inCondition(Condition c, Set<String> divisors) {
        switch (c) {
            case Relational r -> {
                inExpression(r.left(), divisors);
                inExpression(r.right(), divisors);
            }
            case SignCondition s -> inExpression(s.operand(), divisors);
            case Not n -> inCondition(n.inner(), divisors);
            case And a -> {
                inCondition(a.left(), divisors);
                inCondition(a.right(), divisors);
            }
            case Or o -> {
                inCondition(o.left(), divisors);
                inCondition(o.right(), divisors);
            }
        }
    }

    private static void inExpression(Expression e, Set<String> divisors) {
        if (e instanceof BinaryOp b) {
            if (b.op() == BinOp.DIV) {
                allNames(b.right(), divisors);
            }
            inExpression(b.left(), divisors);
            inExpression(b.right(), divisors);
        } else if (e instanceof UnaryMinus m) {
            inExpression(m.operand(), divisors);
        }
    }

    private static void allNames(Expression e, Set<String> into) {
        if (e instanceof Identifier id) {
            into.add(id.name());
        } else if (e instanceof BinaryOp b) {
            allNames(b.left(), into);
            allNames(b.right(), into);
        } else if (e instanceof UnaryMinus m) {
            allNames(m.operand(), into);
        }
    }

    private static void pics(List<DataItem> items, Map<String, TypedPic> into) {
        for (DataItem item : items) {
            item.pic().ifPresent(p -> into.put(item.name(), p));
            pics(item.children(), into);
        }
    }

    /** Feature: equivalence-checker, Property 18: The schema matches the ACCEPT statements. */
    @Property(tries = 100)
    void theSchemaMatchesTheAcceptStatements(@ForAll("programs") Program program) {
        Set<String> performed = new HashSet<>();
        Set<String> divisors = new HashSet<>();
        List<RefAccept> accepts = new ArrayList<>();
        List<String> homes = new ArrayList<>();   // the paragraph an ACCEPT sits in; null for the leading statements
        List<RefAccept> found = new ArrayList<>();
        collect(program.leadingStatements(), false, found, performed, divisors);
        found.forEach(a -> {
            accepts.add(a);
            homes.add(null);
        });
        for (Paragraph paragraph : program.paragraphs()) {
            found = new ArrayList<>();
            collect(paragraph.statements(), false, found, performed, divisors);
            found.forEach(a -> {
                accepts.add(a);
                homes.add(paragraph.name());
            });
        }
        Map<String, TypedPic> pics = new HashMap<>();
        pics(program.workingStorage(), pics);

        InputSchema schema = new InputGenerator().schema(program);
        assertThat(schema.entries()).hasSameSizeAs(accepts);
        for (int index = 0; index < accepts.size(); index++) {
            SchemaEntry entry = schema.entries().get(index);
            RefAccept ref = accepts.get(index);
            boolean inPerformedParagraph = homes.get(index) != null && performed.contains(homes.get(index));
            assertThat(entry.index()).isEqualTo(index);
            assertThat(entry.targetName()).isEqualTo(ref.name());
            assertThat(entry.line()).isEqualTo(ref.line());
            assertThat(entry.pic()).isEqualTo(pics.get(ref.name()));
            assertThat(entry.repeatable()).as("repeatable " + ref.name()).isEqualTo(
                    ref.inInlineLoop() || inPerformedParagraph);
            assertThat(entry.divisorTarget()).as("divisor " + ref.name()).isEqualTo(divisors.contains(ref.name()));
            assertThat(entry.fractionOnly()).isEqualTo(entry.pic() instanceof NumericPic n && n.intDigits() == 0);
        }
        assertThat(schema.hasRepeatable()).isEqualTo(schema.entries().stream().anyMatch(SchemaEntry::repeatable));
    }

    // ---- Property 6: generated lines are valid ----

    @Provide
    Arbitrary<TypedPic> syntheticPics() {
        Arbitrary<TypedPic> numeric = Combinators.combine(Arbitraries.integers().between(0, 18),
                Arbitraries.integers().between(0, 18), Arbitraries.of(true, false)).as(Tuple::of)
                .filter(t -> t.get1() + t.get2() >= 1 && t.get1() + t.get2() <= 18)
                .map(t -> (TypedPic) new NumericPic(t.get1(), t.get2(), t.get3()));
        Arbitrary<TypedPic> fractionOnly = Combinators.combine(Arbitraries.integers().between(1, 18),
                Arbitraries.of(true, false)).as((d, signed) -> (TypedPic) new NumericPic(0, d, signed));
        Arbitrary<TypedPic> alnum = Arbitraries.integers().between(1, 300).map(n -> (TypedPic) new AlphanumericPic(n));
        return Arbitraries.frequencyOf(Tuple.of(6, numeric), Tuple.of(2, fractionOnly), Tuple.of(3, alnum));
    }

    @Provide
    Arbitrary<InputSchema> syntheticSchemas() {
        Arbitrary<SchemaEntry> entry = Combinators.combine(syntheticPics(), Arbitraries.of(true, false),
                Arbitraries.of(true, false)).as((pic, divisor, repeatable) -> new SchemaEntry(0, "T", pic, 1, divisor,
                        repeatable));
        return entry.list().ofMinSize(0).ofMaxSize(6).map(list -> {
            List<SchemaEntry> numbered = new ArrayList<>();
            for (int i = 0; i < list.size(); i++) {
                SchemaEntry e = list.get(i);
                numbered.add(new SchemaEntry(i, "T" + i, e.pic(), 10 + i, e.divisorTarget(), e.repeatable()));
            }
            return new InputSchema(numbered);
        });
    }

    @Provide
    Arbitrary<InputSchema> programSchemas() {
        return ProgramArbitraries.arbitraryProgram().map(p -> new InputGenerator().schema(p));
    }

    @Provide
    Arbitrary<InputSchema> anySchema() {
        return Arbitraries.oneOf(syntheticSchemas(), programSchemas());
    }

    private static BigDecimal parse(String line) {
        String text = line.replace("-.", "-0.").replaceFirst("^\\.", "0.");
        if (text.endsWith(".")) {
            text += "0";
        }
        return new BigDecimal(text.startsWith("+") ? text.substring(1) : text);
    }

    /** Feature: equivalence-checker, Property 6: Generated lines are valid. */
    @Property(tries = 100)
    void generatedLinesAreValid(@ForAll("anySchema") InputSchema schema,
                                @ForAll @net.jqwik.api.constraints.IntRange(min = 0, max = 100) int loopBudget,
                                @ForAll long seed,
                                @ForAll @net.jqwik.api.constraints.IntRange(min = 1, max = 4) int runs) {
        InputGenerator generator = new InputGenerator(loopBudget);
        int cycles = 1 + (schema.hasRepeatable() ? loopBudget : 0);
        for (TestInput input : generator.generateAll(schema, seed, runs)) {
            assertThat(input.lines()).hasSize(schema.entries().size() * cycles);
            for (int j = 0; j < input.lines().size(); j++) {
                SchemaEntry entry = schema.entryForLine(j);
                String line = input.lines().get(j);
                assertThat(LineValidity.isValid(entry, line)).as("%s line '%s'", entry.pic(), line).isTrue();
                if (entry.fractionOnly()) {
                    assertThat(line).isEmpty();
                } else if (entry.pic() instanceof NumericPic && entry.divisorTarget()) {
                    assertThat(parse(line).signum()).as("divisor line '%s'", line).isNotZero();
                }
            }
            for (byte b : input.stdinBytes()) {
                assertThat(b).isNotEqualTo((byte) '\r');
            }
            assertThat(input.lines()).noneMatch(l -> l.indexOf('\n') >= 0 || l.indexOf('\r') >= 0);
        }
    }

    // ---- Property 4: determinism ----

    /** Feature: equivalence-checker, Property 4: Input generation is deterministic. */
    @Property(tries = 100)
    void generationIsDeterministic(@ForAll("anySchema") InputSchema schema, @ForAll long seed,
                                   @ForAll @net.jqwik.api.constraints.IntRange(min = 1, max = 12) int runs) {
        InputGenerator generator = new InputGenerator(3);
        List<TestInput> first = generator.generateAll(schema, seed, runs);
        assertThat(generator.generateAll(schema, seed, runs)).isEqualTo(first);
        for (int k = 0; k < runs; k++) {
            assertThat(generator.generate(schema, seed, k)).isEqualTo(first.get(k));
        }
        // A prefix of a longer run is the same list: input k does not depend on the run count.
        assertThat(generator.generateAll(schema, seed, runs + 3).subList(0, runs)).isEqualTo(first);
    }

    /** Changing the generator on purpose changes these; update them in the same commit. */
    private static final Map<String, String> GOLDEN = Map.of(
            "payroll:1", "4785bbeefea692228f412257ae96c2769084cf93b2e20929cc947f5d688f229c",
            "tax-calculator:2", "bc6998b142298782cd561bb7a3e832441393b9ef956e78b21527826d89256bcf",
            "compound-interest:3", "fa776410d252e8a763dc026b2c79d0ff702a70fad4e78d8ac0dd4c49f9265739");
    static String digest(String sample, long seed) throws IOException, NoSuchAlgorithmException {
        String source = Files.readString(RepoPaths.root().resolve("samples/" + sample + ".cbl"));
        InputGenerator generator = new InputGenerator();
        InputSchema schema = generator.schema(new Validator().validate(new FrontEnd().parse(source)));
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        for (TestInput input : generator.generateAll(schema, seed, 100)) {
            byte[] bytes = input.stdinBytes();
            sha.update((bytes.length + ":").getBytes(StandardCharsets.US_ASCII));
            sha.update(bytes);
        }
        return java.util.HexFormat.of().formatHex(sha.digest());
    }

    /** Feature: equivalence-checker, Property 4: golden hashes of three fixed (sample, seed) pairs. */
    @Example
    void goldenHashesAreStable() throws Exception {
        for (var entry : GOLDEN.entrySet()) {
            String[] parts = entry.getKey().split(":");
            assertThat(digest(parts[0], Long.parseLong(parts[1]))).as(entry.getKey()).isEqualTo(entry.getValue());
        }
    }

    // ---- alphanumeric literals of conditions reach their ACCEPT targets ----

    /** Every condition of the program, in no particular order (a reference walk, independent of SchemaBuilder). */
    private static void conditions(List<Statement> statements, List<Condition> out) {
        for (Statement s : statements) {
            switch (s) {
                case If i -> out.add(i.condition());
                case Perform p when p.kind() instanceof PerformUntil u -> out.add(u.until());
                case Perform p when p.kind() instanceof PerformVarying v -> out.add(v.until());
                default -> { }
            }
            conditions(children(s), out);
        }
    }

    /** item name to the alphanumeric literals compared with it anywhere in {@code c} (both operand orders). */
    private static void literalPairs(Condition c, Set<String> alnumItems, Map<String, Set<String>> out) {
        switch (c) {
            case Relational r -> {
                for (Expression[] pair : new Expression[][] {{r.left(), r.right()}, {r.right(), r.left()}}) {
                    if (pair[0] instanceof Identifier id && alnumItems.contains(id.name())
                            && pair[1] instanceof dev.seance.core.ast.StringLiteral s) {
                        out.computeIfAbsent(id.name(), k -> new java.util.LinkedHashSet<>()).add(s.value());
                    }
                }
            }
            case SignCondition s -> { }
            case Not n -> literalPairs(n.inner(), alnumItems, out);
            case And a -> {
                literalPairs(a.left(), alnumItems, out);
                literalPairs(a.right(), alnumItems, out);
            }
            case Or o -> {
                literalPairs(o.left(), alnumItems, out);
                literalPairs(o.right(), alnumItems, out);
            }
        }
    }

    @Provide
    Arbitrary<Program> programsComparingAnAcceptTargetWithALiteral() {
        // A generated program, plus a leading ACCEPT of one of its alphanumeric items and an IF comparing that
        // item with a literal, so every try has at least one (target, literal) pair. The pairs the program
        // already has are checked as well.
        Arbitrary<String> literal = Arbitraries.strings().withCharRange(' ', '~').ofMinLength(0).ofMaxLength(25);
        return Combinators.combine(ProgramArbitraries.arbitraryProgram(), literal, Arbitraries.of(true, false),
                Arbitraries.integers().between(0, 1000)).as((program, text, literalFirst, pick) -> {
                    Map<String, TypedPic> pics = new HashMap<>();
                    pics(program.workingStorage(), pics);
                    List<String> alnum = pics.entrySet().stream().filter(e -> e.getValue() instanceof AlphanumericPic)
                            .map(Map.Entry::getKey).sorted().toList();
                    Identifier target = new Identifier(alnum.get(pick % alnum.size()));
                    Expression lit = new dev.seance.core.ast.StringLiteral(text);
                    Relational compare = literalFirst
                            ? new Relational(lit, dev.seance.core.ast.RelOp.EQ, target)
                            : new Relational(target, dev.seance.core.ast.RelOp.NE, lit);
                    List<Statement> leading = new ArrayList<>();
                    leading.add(new Accept(target, 0, 0, ""));
                    leading.add(new If(compare, List.of(new dev.seance.core.ast.Continue(0, 0, "")), List.of(), 0, 0,
                            ""));
                    leading.addAll(program.leadingStatements());
                    return new Validator().validate(new Program(program.programId(), program.workingStorage(), leading,
                            program.paragraphs(), program.line()));
                });
    }

    /**
     * For a program in which an alphanumeric ACCEPT target is compared with a literal L in a condition, and any
     * seed, with runs at least the number of literals of the target, some run gives the target L cut to the
     * field length.
     */
    @Property
    @dev.seance.core.TieredTries(30)
    void everyLiteralComparedWithAnAcceptTargetIsTried(
            @ForAll("programsComparingAnAcceptTargetWithALiteral") Program program, @ForAll long seed,
            @ForAll @net.jqwik.api.constraints.IntRange(min = 0, max = 3) int extraRuns,
            @ForAll @net.jqwik.api.constraints.IntRange(min = 0, max = 3) int loopBudget) {
        Map<String, TypedPic> pics = new HashMap<>();
        pics(program.workingStorage(), pics);
        Set<String> alnumItems = new HashSet<>();
        pics.forEach((name, pic) -> {
            if (pic instanceof AlphanumericPic) {
                alnumItems.add(name);
            }
        });
        List<Condition> all = new ArrayList<>();
        conditions(program.leadingStatements(), all);
        program.paragraphs().forEach(p -> conditions(p.statements(), all));
        Map<String, Set<String>> pairs = new HashMap<>();
        all.forEach(c -> literalPairs(c, alnumItems, pairs));

        InputGenerator generator = new InputGenerator(loopBudget);
        InputSchema schema = generator.schema(program);
        int checked = 0;
        for (SchemaEntry entry : schema.entries()) {
            Set<String> literals = pairs.get(entry.targetName());
            if (literals == null || literals.size() > SchemaBuilder.MAX_LITERALS_PER_ITEM) {
                continue;
            }
            int length = ((AlphanumericPic) entry.pic()).length();
            List<TestInput> inputs = generator.generateAll(schema, seed, literals.size() + extraRuns);
            Set<String> seen = new HashSet<>();
            for (TestInput input : inputs) {
                for (int j = entry.index(); j < input.lines().size(); j += schema.entries().size()) {
                    seen.add(input.lines().get(j));
                }
            }
            for (String literal : literals) {
                String cut = literal.length() > length ? literal.substring(0, length) : literal;
                assertThat(seen).as("%s PIC X(%d) literal '%s'", entry.targetName(), length, literal).contains(cut);
            }
            checked++;
        }
        // The first entry is the injected ACCEPT; it is checked unless its item has more than 16 literals.
        if (pairs.get(schema.entries().get(0).targetName()).size() <= SchemaBuilder.MAX_LITERALS_PER_ITEM) {
            assertThat(checked).as("targets with literals").isPositive();
        }
    }

    // ---- Property 7: ACCEPT stores exactly the written value ----

    /** Feature: equivalence-checker, Property 7: ACCEPT stores exactly the written value. */
    @Property(tries = 100)
    void acceptStoresExactlyTheWrittenValue(@ForAll("anySchema") InputSchema schema, @ForAll long seed) {
        for (TestInput input : new InputGenerator(2).generateAll(schema, seed, 3)) {
            for (int j = 0; j < input.lines().size(); j++) {
                SchemaEntry entry = schema.entryForLine(j);
                if (!(entry.pic() instanceof NumericPic pic)) {
                    continue;
                }
                String line = input.lines().get(j);
                CobolNumeric target = new CobolNumeric(pic.intDigits(), pic.decDigits(), pic.signed());
                try {
                    CobolIO.bind(new ByteArrayInputStream((line + "\n").getBytes(StandardCharsets.ISO_8859_1)),
                            new ByteArrayOutputStream());
                    CobolIO.acceptInto(target);
                } finally {
                    CobolIO.bind(new ByteArrayInputStream(new byte[0]), new ByteArrayOutputStream());
                }
                BigDecimal expected = entry.fractionOnly() ? BigDecimal.ZERO.setScale(pic.decDigits())
                        : parse(line).setScale(pic.decDigits());
                assertThat(target.value()).as("line '%s' for %s", line, pic).isEqualByComparingTo(expected);
            }
        }
    }
}
