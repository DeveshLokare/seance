package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.seance.core.ast.NumericPic;
import java.math.BigDecimal;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class NumericDomainTest {

    @Test
    void canonicalTextHasOneSpelling() {
        assertThat(NumericDomain.canonical(new BigDecimal("0.50"))).isEqualTo(".5");
        assertThat(NumericDomain.canonical(new BigDecimal("-0.05"))).isEqualTo("-.05");
        assertThat(NumericDomain.canonical(new BigDecimal("100.0"))).isEqualTo("100");
        assertThat(NumericDomain.canonical(new BigDecimal("1E+2"))).isEqualTo("100");
        assertThat(NumericDomain.canonical(new BigDecimal("-0.0"))).isEqualTo("0");
        assertThat(NumericDomain.canonical(BigDecimal.ZERO)).isEqualTo("0");
        assertThat(NumericDomain.canonical(new BigDecimal("12.5"))).isEqualTo("12.5");
    }

    @Test
    void unsigned3V2HasMaximum999Point9AndMinimumZero() {
        NumericDomain d = new NumericDomain(new NumericPic(3, 2, false), false);
        assertThat(d.boundaryKeys()).contains("999.9", "999.8", "0", ".01", "5", ".5", ".05");
        assertThat(d.boundaryKeys()).doesNotContain("999.99").noneMatch(k -> k.startsWith("-"));
    }

    @Test
    void signed3V2HasMinimumMinus999() {
        NumericDomain d = new NumericDomain(new NumericPic(3, 2, true), false);
        assertThat(d.boundaryKeys()).contains("-999", "-998", "-1", "999.9");
    }

    @Test
    void signedSingleDigitHasNoNegatives() {
        NumericDomain d = new NumericDomain(new NumericPic(1, 0, true), false);
        assertThat(d.boundaryKeys()).noneMatch(k -> k.startsWith("-") || k.startsWith("random:neg"));
        Random random = new Random(1);
        for (int i = 0; i < 500; i++) {
            assertThat(d.uniform(random)).doesNotStartWith("-");
        }
    }

    @Test
    void smallestPositiveAndNegativeClosestToZero() {
        assertThat(new NumericDomain(new NumericPic(1, 2, false), false).boundaryKeys()).contains(".01");
        assertThat(new NumericDomain(new NumericPic(1, 2, true), false).boundaryKeys()).contains("-.1", ".01");
    }

    @Test
    void aFractionOnlyPicHasNoNumericDomain() {
        assertThatThrownBy(() -> new NumericDomain(new NumericPic(0, 2, false), false))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aDivisorTargetNeverGetsZero() {
        NumericPic[] pics = {new NumericPic(1, 0, false), new NumericPic(3, 2, true), new NumericPic(1, 1, false)};
        for (NumericPic pic : pics) {
            NumericDomain d = new NumericDomain(pic, true);
            assertThat(d.boundaryKeys()).doesNotContain("0");
            Random random = new Random(7);
            for (int i = 0; i < 2_000; i++) {
                assertThat(new BigDecimal(d.line(random).replace("-.", "-0.").replaceFirst("^\\.", "0.")).signum())
                        .as(pic + " line").isNotZero();
            }
        }
    }

    @Test
    void everyDrawIsAValidLine() {
        NumericPic[] pics = {new NumericPic(1, 0, false), new NumericPic(1, 0, true), new NumericPic(3, 2, true),
            new NumericPic(9, 9, true), new NumericPic(2, 1, false), new NumericPic(1, 5, true)};
        for (NumericPic pic : pics) {
            NumericDomain d = new NumericDomain(pic, false);
            Random random = new Random(11);
            for (int i = 0; i < 2_000; i++) {
                assertThat(LineValidity.isValid(pic, d.line(random))).as(pic.toString()).isTrue();
            }
        }
    }

    @Test
    void drawsAreReproducibleFromTheSeed() {
        NumericDomain d = new NumericDomain(new NumericPic(7, 2, true), false);
        Random a = new Random(5);
        Random b = new Random(5);
        for (int i = 0; i < 100; i++) {
            assertThat(d.line(a)).isEqualTo(d.line(b));
        }
    }

    @Test
    void constantsAndTheirNeighboursBecomeBoundaryItems() {
        NumericDomain d = new NumericDomain(new NumericPic(3, 0, false), false,
                List.of(new BigDecimal("100"), new BigDecimal("0")));
        assertThat(d.boundaryKeys()).contains("100", "99", "101", "0", "1");
    }

    @Test
    void neighboursUseTheUnitOfTheTargetAndStayExpressible() {
        // PIC 9(3)V9 holds 4 characters: 99.9, 99.8 and 100 fit.
        NumericDomain wide = new NumericDomain(new NumericPic(3, 1, false), false, List.of(new BigDecimal("99.9")));
        assertThat(wide.boundaryKeys()).contains("99.9", "99.8", "100");
        // PIC 9(2)V9 holds 3 characters: 99.9 does not fit, so it and its neighbours are left out.
        NumericDomain narrow = new NumericDomain(new NumericPic(2, 1, false), false, List.of(new BigDecimal("99.9")));
        assertThat(narrow.boundaryKeys()).doesNotContain("99.9", "100");
    }
    @Test
    void aConstantNeverMakesZeroABoundaryItemOfADivisorTarget() {
        NumericDomain d = new NumericDomain(new NumericPic(3, 0, false), true, List.of(BigDecimal.ONE));
        assertThat(d.boundaryKeys()).doesNotContain("0").contains("1", "2");
    }
}