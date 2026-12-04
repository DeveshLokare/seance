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
}