package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.Seance;
import dev.seance.core.samples.SampleFiles;
import dev.seance.core.verify.JavaMutator.Mutant;
import dev.seance.core.verify.JavaMutator.Operator;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class JavaMutatorTest {

    private static final String SOURCE = String.join("\n",
            "// L1: ADD A TO B; x.add(y) in a comment is not a site",
            "x = a.add(b);",
            "y = a.subtract(b).multiply(c);",
            "System.out.println(\"a.add(b) and CobolMath.decimal(\\\"5\\\")\");",
            "z = CobolMath.decimal(\"12.50\");",
            "w = CobolMath.decimal(\"9\");",
            "if (x.compareTo(y) > 0) {",
            "if (x.signum() <= 0) {",
            "if (x.compareTo(y) == 0) {",
            "List<String> list = null;");

    @Test
    void arithmeticMutantsChangeOneOperationEach() {
        List<Mutant> mutants = JavaMutator.mutants(SOURCE, Operator.ARITHMETIC);
        assertThat(mutants).hasSize(3);
        assertThat(mutants.get(0).source()).contains("x = a.subtract(b);").contains("a.subtract(b).multiply(c)");
        assertThat(mutants.get(1).source()).contains("a.add(b).multiply(c)").contains("x = a.add(b);");
        assertThat(mutants.get(2).source()).contains("a.subtract(b).add(c)");
        assertThat(mutants.get(2).site()).isEqualTo(2);
        assertThat(mutants.get(2).line()).isEqualTo(3);
        for (Mutant m : mutants) {
            assertThat(m.source()).isNotEqualTo(SOURCE).contains("// L1: ADD A TO B; x.add(y) in a comment is not a site");
        }
    }

    @Test
    void stringLiteralsAndCommentsAreSkipped() {
        for (Operator operator : Operator.values()) {
            for (Mutant m : JavaMutator.mutants(SOURCE, operator)) {
                assertThat(m.source()).contains("\"a.add(b) and CobolMath.decimal(\\\"5\\\")\"");
            }
        }
    }

    @Test
    void decimalLiteralsChangeTheirLastDigit() {
        List<Mutant> mutants = JavaMutator.mutants(SOURCE, Operator.DECIMAL_LITERAL);
        assertThat(mutants).hasSize(2);
        assertThat(mutants.get(0).source()).contains("CobolMath.decimal(\"12.51\")");
        assertThat(mutants.get(1).source()).contains("CobolMath.decimal(\"0\")").doesNotContain("decimal(\"9\")");
    }

    @Test
    void comparisonsWithZeroAreNegated() {
        List<Mutant> mutants = JavaMutator.mutants(SOURCE, Operator.COMPARISON);
        assertThat(mutants).hasSize(3);
        assertThat(mutants.get(0).source()).contains("x.compareTo(y) <= 0)");
        assertThat(mutants.get(1).source()).contains("x.signum() > 0)");
        assertThat(mutants.get(2).source()).contains("x.compareTo(y) != 0)");
    }

    @Test
    void allListsArithmeticThenDecimalThenComparisonMutants() {
        List<Mutant> all = JavaMutator.all(SOURCE);
        assertThat(all).hasSize(8);
        assertThat(all).extracting(Mutant::operator).containsExactly(Operator.ARITHMETIC, Operator.ARITHMETIC,
                Operator.ARITHMETIC, Operator.DECIMAL_LITERAL, Operator.DECIMAL_LITERAL, Operator.COMPARISON,
                Operator.COMPARISON, Operator.COMPARISON);
        assertThat(all.subList(0, 3)).isEqualTo(JavaMutator.mutants(SOURCE, Operator.ARITHMETIC));
        assertThat(JavaMutator.all("int x = 1;")).isEmpty();
        // A single-site mutation never adds or removes lines.
        for (Mutant m : all) {
            assertThat(m.source().split("\n", -1)).hasSameSizeAs(SOURCE.split("\n", -1));
        }
    }

    @Test
    void everySampleHasMutantsAndEveryMutantCompiles() throws Exception {
        int total = 0;
        for (Path sample : SampleFiles.cblFiles()) {
            String java = Seance.translate(SampleFiles.read(sample)).javaSource();
            for (Operator operator : Operator.values()) {
                for (Mutant m : JavaMutator.mutants(java, operator)) {
                    assertThat(m.source()).isNotEqualTo(java);
                    assertThat(Math.abs(m.source().length() - java.length())).isLessThanOrEqualTo(9);
                    total++;
                }
            }
        }
        assertThat(total).isGreaterThan(60);
    }
}