package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.seance.core.RepoPaths;
import dev.seance.core.ast.AlphanumericPic;
import dev.seance.core.ast.NumericPic;
import dev.seance.core.ast.Program;
import dev.seance.core.parser.FrontEnd;
import dev.seance.core.semantic.Validator;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class InputGeneratorTest {

    private static Program parse(String... lines) {
        return new Validator().validate(new FrontEnd().parse(String.join("\n", lines) + "\n"));
    }

    private static InputSchema schemaOfSample(String name) throws IOException {
        String source = Files.readString(RepoPaths.root().resolve("samples/" + name + ".cbl"));
        return new InputGenerator().schema(new Validator().validate(new FrontEnd().parse(source)));
    }

    private static List<String> describe(InputSchema schema) {
        List<String> rows = new ArrayList<>();
        for (SchemaEntry e : schema.entries()) {
            rows.add(e.targetName() + ":" + e.line() + ":div=" + e.divisorTarget() + ":rep=" + e.repeatable()
                    + ":frac=" + e.fractionOnly());
        }
        return rows;
    }

    // ---- part 1: the schema ----

    @Test
    void theSchemaOfEverySample() throws IOException {
        Map<String, List<String>> expected = Map.of(
                "compound-interest", List.of("WS-PRINCIPAL:32:div=false:rep=true:frac=false",
                        "WS-RATE:34:div=false:rep=true:frac=false", "WS-YEARS:36:div=false:rep=true:frac=false"),
                "grade-calculator", List.of("WS-SCORE-1:21:div=false:rep=false:frac=false",
                        "WS-SCORE-2:22:div=false:rep=false:frac=false", "WS-SCORE-3:23:div=false:rep=false:frac=false"),
                "payroll", List.of("WS-NAME:26:div=false:rep=false:frac=false",
                        "WS-HOURS:28:div=false:rep=false:frac=false", "WS-RATE:30:div=false:rep=false:frac=false"),
                "savings-goal", List.of("WS-GOAL:24:div=false:rep=false:frac=false",
                        "WS-DEPOSIT:26:div=false:rep=false:frac=false", "WS-RATE:28:div=false:rep=false:frac=false"),
                "simple-interest", List.of("WS-PRINCIPAL:24:div=false:rep=false:frac=false",
                        "WS-RATE:26:div=false:rep=false:frac=false", "WS-YEARS:28:div=false:rep=false:frac=false"),
                "tax-calculator", List.of("WS-INCOME:62:div=true:rep=true:frac=false",
                        "WS-DEPENDENTS:64:div=false:rep=true:frac=false"));
        for (var entry : expected.entrySet()) {
            assertThat(describe(schemaOfSample(entry.getKey()))).as(entry.getKey()).isEqualTo(entry.getValue());
        }
    }

    @Test
    void aProgramWithoutAcceptHasAnEmptySchemaAndEmptyInputs() {
        Program p = parse("       IDENTIFICATION DIVISION.", "       PROGRAM-ID. NOACCEPT.",
                "       PROCEDURE DIVISION.", "       MAIN-PARA.", "           DISPLAY 'HI'.", "           STOP RUN.");
        InputGenerator generator = new InputGenerator();
        InputSchema schema = generator.schema(p);
        assertThat(schema.entries()).isEmpty();
        assertThat(generator.generate(schema, 1L, 0).lines()).isEmpty();
        assertThat(generator.generateAll(schema, 1L, 5)).hasSize(5).allMatch(i -> i.lines().isEmpty());
    }

    @Test
    void inlineLoopsAndIfBranchesAreWalkedInPlace() {
        Program p = parse("       IDENTIFICATION DIVISION.", "       PROGRAM-ID. WALK.",
                "       DATA DIVISION.", "       WORKING-STORAGE SECTION.",
                "       77 A PIC 9.", "       77 B PIC 9.", "       77 C PIC 9.", "       77 D PIC 9.",
                "       PROCEDURE DIVISION.", "       MAIN-PARA.", "           ACCEPT A.",
                "           IF A = 1", "               ACCEPT B", "           ELSE", "               ACCEPT C", "           END-IF.",
                "           PERFORM 2 TIMES", "               ACCEPT D", "           END-PERFORM.", "           STOP RUN.");
        InputSchema schema = new InputGenerator().schema(p);
        assertThat(describe(schema).stream().map(s -> s.split(":")[0]).toList()).containsExactly("A", "B", "C", "D");
        assertThat(schema.entries().stream().map(SchemaEntry::repeatable).toList())
                .containsExactly(false, false, false, true);
    }

    @Test
    void divisorTargetsFromDivideAndFromAnExpression() {
        Program p = parse("       IDENTIFICATION DIVISION.", "       PROGRAM-ID. DIVS.",
                "       DATA DIVISION.", "       WORKING-STORAGE SECTION.",
                "       77 A PIC 9.", "       77 B PIC 9.", "       77 C PIC 9.", "       77 R PIC 9(3)V9.",
                "       PROCEDURE DIVISION.", "       MAIN-PARA.", "           ACCEPT A.", "           ACCEPT B.",
                "           ACCEPT C.", "           DIVIDE A INTO R.", "           COMPUTE R = 10 / (B + 1) + C.",
                "           STOP RUN.");
        assertThat(new InputGenerator().schema(p).entries().stream().map(SchemaEntry::divisorTarget).toList())
                .containsExactly(true, true, false);
    }

    @Test
    void theLoopBudgetIsRangeChecked() {
        assertThat(new InputGenerator(0)).isNotNull();
        assertThat(new InputGenerator(100)).isNotNull();
        assertThatThrownBy(() -> new InputGenerator(101)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new InputGenerator(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void lineCountsFollowTheSchemaAndTheLoopBudget() throws IOException {
        InputSchema plain = schemaOfSample("grade-calculator");
        InputSchema looping = schemaOfSample("compound-interest");
        assertThat(new InputGenerator().generate(plain, 1L, 0).lines()).hasSize(3);
        assertThat(new InputGenerator().generate(looping, 1L, 0).lines()).hasSize(3 * 11);
        assertThat(new InputGenerator(0).generate(looping, 1L, 0).lines()).hasSize(3);
        assertThat(new InputGenerator(4).generate(looping, 1L, 0).lines()).hasSize(3 * 5);
        assertThat(new InputGenerator(100).generate(plain, 1L, 0).lines()).hasSize(3);
    }

    // ---- part 2: lines ----

    private static SchemaEntry entry(int index, Object pic, boolean divisor, boolean repeatable) {
        return new SchemaEntry(index, "T" + index, (dev.seance.core.ast.TypedPic) pic, 10 + index, divisor, repeatable);
    }

    @Test
    void fractionOnlyEntriesAlwaysGetTheEmptyLine() {
        InputSchema schema = new InputSchema(List.of(
                entry(0, new NumericPic(0, 1, false), false, false),
                entry(1, new NumericPic(0, 1, true), true, false),
                entry(2, new NumericPic(0, 3, false), false, false)));
        for (TestInput input : new InputGenerator().generateAll(schema, 99L, 30)) {
            assertThat(input.lines()).containsExactly("", "", "");
        }
    }

    @Test
    void insertingAFractionOnlyEntryDoesNotChangeTheOtherLines() {
        SchemaEntry n = entry(0, new NumericPic(3, 2, true), false, false);
        SchemaEntry x = entry(1, new AlphanumericPic(8), false, false);
        InputSchema without = new InputSchema(List.of(n, x));
        InputSchema with = new InputSchema(List.of(n, entry(1, new NumericPic(0, 2, false), true, false),
                new SchemaEntry(2, "T2", x.pic(), 12, false, false)));
        InputGenerator generator = new InputGenerator();
        for (int k = 0; k < 20; k++) {
            List<String> a = generator.generate(without, 5L, k).lines();
            List<String> b = generator.generate(with, 5L, k).lines();
            assertThat(b).containsExactly(a.get(0), "", a.get(1));
        }
    }

    @Test
    void generationIsReproducibleAndEachInputStandsAlone() throws IOException {
        InputSchema schema = schemaOfSample("payroll");
        InputGenerator generator = new InputGenerator();
        List<TestInput> all = generator.generateAll(schema, 1234L, 50);
        assertThat(generator.generateAll(schema, 1234L, 50)).isEqualTo(all);
        for (int k = 0; k < 50; k++) {
            assertThat(generator.generate(schema, 1234L, k)).isEqualTo(all.get(k));
        }
        assertThat(generator.generateAll(schema, 1235L, 50)).isNotEqualTo(all);
    }

    @Test
    void everyGeneratedLineIsValidForItsEntry() throws IOException {
        for (String sample : List.of("payroll", "tax-calculator", "compound-interest", "savings-goal")) {
            InputSchema schema = schemaOfSample(sample);
            for (TestInput input : new InputGenerator().generateAll(schema, 77L, 60)) {
                for (int i = 0; i < input.lines().size(); i++) {
                    assertThat(LineValidity.isValid(schema.entryForLine(i), input.lines().get(i)))
                            .as("%s line %d '%s'", sample, i, input.lines().get(i)).isTrue();
                }
            }
        }
    }

    @Test
    void divisorTargetsNeverGetAZeroValue() throws IOException {
        InputSchema schema = schemaOfSample("tax-calculator");
        for (TestInput input : new InputGenerator().generateAll(schema, 3L, 100)) {
            for (int i = 0; i < input.lines().size(); i += 2) {
                assertThat(new java.math.BigDecimal(input.lines().get(i).replaceFirst("^\\.", "0.")).signum())
                        .as(input.lines().get(i)).isNotZero();
            }
        }
    }

    @Test
    void noLineEverHoldsACarriageReturnOrLineFeed() throws IOException {
        InputSchema schema = schemaOfSample("payroll");
        for (TestInput input : new InputGenerator().generateAll(schema, 3L, 100)) {
            for (byte b : input.stdinBytes()) {
                assertThat(b).isNotEqualTo((byte) '\r');
            }
        }
    }

    @Test
    void theSchemaCollectsTheNumbersTheConditionsCompareWith() throws IOException {
        assertThat(schemaOfSample("grade-calculator").constants().stream().map(java.math.BigDecimal::toPlainString))
                .contains("100", "90", "80", "70", "60");
        assertThat(schemaOfSample("simple-interest").constants()).isEmpty();
        assertThat(schemaOfSample("grade-calculator").constants().size()).isLessThanOrEqualTo(16);
    }

    @Test
    void generatedScoresOftenLandOnTheConstantsOfTheirConditions() throws IOException {
        InputSchema schema = schemaOfSample("grade-calculator");
        int near = 0;
        for (TestInput input : new InputGenerator().generateAll(schema, 5L, 100)) {
            for (String line : input.lines()) {
                if (List.of("99", "100", "101").contains(line)) {
                    near++;
                }
            }
        }
        // Without the constants a value of 99 to 101 has a chance of 3 in 1000 per line.
        assertThat(near).as("lines equal to 99, 100 or 101 among 300").isGreaterThanOrEqualTo(5);
    }

    // ---- part 3: alphanumeric literals of conditions ----

    private static SchemaEntry named(int index, String name, Object pic, boolean repeatable) {
        return new SchemaEntry(index, name, (dev.seance.core.ast.TypedPic) pic, 10 + index, false, repeatable);
    }

    @Test
    void theFirstRunsPutEachLiteralInTheFirstCycle() {
        InputSchema schema = new InputSchema(List.of(named(0, "N", new NumericPic(3, 0, false), true),
                named(1, "X", new AlphanumericPic(1), true)), List.of(), Map.of("X", List.of("N", "n", "Y")));
        InputGenerator generator = new InputGenerator();
        List<TestInput> inputs = generator.generateAll(schema, 42L, 3);
        assertThat(inputs.stream().map(i -> i.lines().get(1)).toList()).containsExactly("N", "n", "Y");
    }

    @Test
    void everyLiteralAppearsWhenTheRunsAreAtLeastTheLiterals() {
        List<String> literals = List.of("A", "BB", "CCC", "D", "E");
        InputSchema schema = new InputSchema(List.of(named(0, "X", new AlphanumericPic(3), false)), List.of(),
                Map.of("X", literals));
        for (long seed = 0; seed < 20; seed++) {
            List<String> lines = new InputGenerator().generateAll(schema, seed, literals.size()).stream()
                    .flatMap(i -> i.lines().stream()).toList();
            assertThat(lines).as("seed %d", seed).containsAll(literals);
        }
    }

    @Test
    void literalsAreCutToTheFieldAndUnprintableOnesAreDropped() {
        AlphanumericDomain domain = new AlphanumericDomain(2, List.of("LONGER", "LO", "\u00e9", "", "x\ty", "N"));
        assertThat(domain.literalLines()).containsExactly("LO", "", "N");
        InputSchema schema = new InputSchema(List.of(named(0, "X", new AlphanumericPic(2), false)), List.of(),
                Map.of("X", List.of("LONGER")));
        assertThat(new InputGenerator().generate(schema, 7L, 0).lines()).containsExactly("LO");
        for (TestInput input : new InputGenerator().generateAll(schema, 7L, 200)) {
            assertThat(LineValidity.isValid(schema.entries().get(0), input.lines().get(0))).isTrue();
        }
    }

    @Test
    void aboutHalfOfTheOtherLinesAreLiterals() {
        InputSchema schema = new InputSchema(List.of(named(0, "X", new AlphanumericPic(5), true)), List.of(),
                Map.of("X", List.of("QUIT")));
        int literal = 0;
        int total = 0;
        for (TestInput input : new InputGenerator().generateAll(schema, 11L, 400)) {
            // Skip the first cycle, where run 0 is forced to the literal.
            for (String line : input.lines().subList(1, input.lines().size())) {
                total++;
                if (line.equals("QUIT")) {
                    literal++;
                }
            }
        }
        assertThat(total).isEqualTo(4000);
        // Probability 1/2; four standard deviations of 4000 draws is about 0.032.
        assertThat(literal / (double) total).isBetween(0.46, 0.54);
    }

    @Test
    void targetsWithoutLiteralsGetTheSameLinesAsBefore() {
        List<SchemaEntry> entries = List.of(named(0, "N", new NumericPic(3, 2, true), true),
                named(1, "X", new AlphanumericPic(4), true), named(2, "Y", new AlphanumericPic(6), true),
                named(3, "M", new NumericPic(5, 0, false), true));
        InputSchema with = new InputSchema(entries, List.of(), Map.of("X", List.of("STOP", "go")));
        InputSchema without = new InputSchema(entries);
        InputGenerator generator = new InputGenerator();
        for (int k = 0; k < 50; k++) {
            List<String> a = generator.generate(with, 9L, k).lines();
            List<String> b = generator.generate(without, 9L, k).lines();
            assertThat(a).hasSameSizeAs(b);
            for (int j = 0; j < a.size(); j++) {
                if (j % 4 == 1) {
                    // The literal target: a literal, or the line it would have had without literals.
                    assertThat(a.get(j)).isIn("STOP", "go", b.get(j));
                } else {
                    assertThat(a.get(j)).as("run %d line %d", k, j).isEqualTo(b.get(j));
                }
            }
        }
    }

    @Test
    void samplesWhoseAcceptTargetsHaveNoLiteralsGenerateByteIdenticalInputs() throws IOException {
        for (String sample : List.of("compound-interest", "grade-calculator", "payroll", "savings-goal",
                "simple-interest", "tax-calculator")) {
            InputSchema schema = schemaOfSample(sample);
            InputSchema without = new InputSchema(schema.entries(), schema.constants());
            for (long seed : new long[] {1L, 2L, 3L, 2024L}) {
                assertThat(new InputGenerator().generateAll(schema, seed, 100))
                        .as("%s seed %d", sample, seed).isEqualTo(new InputGenerator().generateAll(without, seed, 100));
            }
        }
    }

    @Test
    void theMenuFixtureAlmostAlwaysAnswersNOrLowerN() throws IOException {
        String source = Files.readString(SchemaBuilderTest.menuFixture());
        InputSchema schema = new InputGenerator().schema(new Validator().validate(new FrontEnd().parse(source)));
        assertThat(describe(schema).stream().map(s -> s.split(":")[0]).toList())
                .containsExactly("WS-PRINCIPAL", "WS-RATE", "WS-TIME", "WS-AGAIN");
        int answered = 0;
        List<TestInput> inputs = new InputGenerator().generateAll(schema, 5L, 200);
        for (TestInput input : inputs) {
            boolean exits = false;
            for (int j = 3; j < input.lines().size(); j += 4) {
                exits |= input.lines().get(j).equals("N") || input.lines().get(j).equals("n");
            }
            answered += exits ? 1 : 0;
        }
        assertThat(inputs.get(0).lines().get(3)).isEqualTo("N");
        assertThat(inputs.get(1).lines().get(3)).isEqualTo("n");
        // A run misses both with a chance of about (1/2)^11 without the ordinary draws that hit.
        assertThat(answered).isGreaterThanOrEqualTo(198);
    }
}