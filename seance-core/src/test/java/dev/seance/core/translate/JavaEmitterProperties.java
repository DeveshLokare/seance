package dev.seance.core.translate;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

import dev.seance.core.Seance;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * Feature: java-translator, Property 10: operand roles. One generated COBOL program applies every ADD,
 * SUBTRACT, MULTIPLY and DIVIDE form to fresh copies of the operands and displays each receiving field;
 * the translated, compiled and run output must equal the oracle (the formulas of cobol-semantics.md, a
 * 38-digit truncated quotient, and the string-based {@link ReferenceStore}).
 */
class JavaEmitterProperties {

    private static final int INT = 7;
    private static final int DEC = 2;

    @Provide
    Arbitrary<BigDecimal> operands() {
        // A and B: up to 5 integer digits, 2 decimals, either sign, never zero (they are divisors too).
        return Arbitraries.bigIntegers().between(BigInteger.valueOf(-9_999_999), BigInteger.valueOf(9_999_999))
                .filter(v -> v.signum() != 0).map(v -> new BigDecimal(v, DEC));
    }

    @Provide
    Arbitrary<BigDecimal> receivers() {
        BigInteger limit = BigInteger.TEN.pow(INT + DEC).subtract(BigInteger.ONE);
        return Arbitraries.bigIntegers().between(limit.negate(), limit).map(v -> new BigDecimal(v, DEC));
    }

    /** Feature: java-translator, Property 10. */
    @Property(tries = 100)
    void everyArithmeticFormUsesTheRightOperandRoles(
            @ForAll("operands") BigDecimal a, @ForAll("operands") BigDecimal b,
            @ForAll("receivers") BigDecimal c0, @ForAll("receivers") BigDecimal c1, @ForAll boolean rounded) {
        String r = rounded ? " ROUNDED" : "";
        List<String> data = new ArrayList<>(List.of(
                "77 A PIC S9(5)V99 VALUE " + a.toPlainString() + ".",
                "77 B PIC S9(5)V99 VALUE " + b.toPlainString() + "."));
        List<String> statements = new ArrayList<>(List.of("P1."));
        List<String> expected = new ArrayList<>();

        BigDecimal sum = a.add(b);
        MathContext division = new MathContext(38, RoundingMode.DOWN);

        // name, statement, expected value (unrounded, unscaled: the oracle stores it)
        form(data, statements, expected, "R1", c0, "ADD A B TO R1" + r, c0.add(sum), rounded);
        form(data, statements, expected, "R2", c0, "ADD A B TO R2" + r + " R3", c0.add(sum), rounded);
        form(data, statements, expected, "R3", c1, null, c1.add(sum), false);
        form(data, statements, expected, "R4", c0, "ADD A B GIVING R4" + r, sum, rounded);
        form(data, statements, expected, "R5", c0, "SUBTRACT A B FROM R5" + r, c0.subtract(sum), rounded);
        form(data, statements, expected, "R6", c0, "SUBTRACT A FROM B GIVING R6" + r, b.subtract(a), rounded);
        form(data, statements, expected, "R7", c0, "SUBTRACT A B FROM C1X GIVING R7" + r, c1.subtract(sum), rounded);
        form(data, statements, expected, "R8", c0, "MULTIPLY A BY R8" + r, a.multiply(c0), rounded);
        form(data, statements, expected, "R9", c0, "MULTIPLY A BY B GIVING R9" + r, a.multiply(b), rounded);
        form(data, statements, expected, "R10", c0, "DIVIDE A INTO R10" + r, c0.divide(a, division), rounded);
        form(data, statements, expected, "R11", c0, "DIVIDE A INTO B GIVING R11" + r, b.divide(a, division), rounded);
        form(data, statements, expected, "R12", c0, "DIVIDE A BY B GIVING R12" + r, a.divide(b, division), rounded);
        data.add("77 C1X PIC S9(7)V99 VALUE " + c1.toPlainString() + ".");

        // The program needs no statement for R3 of the two-target ADD: it is filled by "ADD ... R2 R3".
        List<String> procedure = new ArrayList<>();
        procedure.add("P1.");
        for (String s : statements.subList(1, statements.size())) {
            procedure.add("  " + s);
        }
        for (int k = 1; k <= 12; k++) {
            procedure.add("  DISPLAY 'R" + k + " ' R" + k);
        }
        procedure.set(procedure.size() - 1, procedure.get(procedure.size() - 1) + ".");

        String cobol = TranslatorTestSupport.source("ROLES", data, procedure.toArray(String[]::new));
        String actual = RunHarness.run(Seance.translate(cobol), new byte[0]);

        StringBuilder want = new StringBuilder();
        for (int k = 0; k < 12; k++) {
            want.append("R").append(k + 1).append(' ').append(expected.get(k)).append('\n');
        }
        assertThat(actual).as("program:\n" + cobol).isEqualTo(want.toString());
    }

    /**
     * Declares a receiving field with its initial value, adds the statement (unless it is null), and records
     * the display text the field must have afterwards.
     */
    private static void form(List<String> data, List<String> statements, List<String> expected, String field,
            BigDecimal initial, String statement, BigDecimal result, boolean rounded) {
        data.add("77 " + field + " PIC S9(" + INT + ")V9(" + DEC + ") VALUE " + initial.toPlainString() + ".");
        if (statement != null) {
            statements.add(statement + ".");
        }
        String stored = ReferenceStore.fit(result.toPlainString(), INT, DEC, true, rounded);
        expected.add(display(stored));
    }

    /** Test-side DISPLAY form of a canonical stored value: sign, 7 integer digits, point, 2 decimals. */
    static String display(String stored) {
        boolean negative = stored.startsWith("-");
        String body = negative ? stored.substring(1) : stored;
        int dot = body.indexOf('.');
        String integer = body.substring(0, dot);
        String fraction = body.substring(dot + 1);
        return (negative ? "-" : "+") + "0".repeat(INT - integer.length()) + integer + "." + fraction;
    }
}
