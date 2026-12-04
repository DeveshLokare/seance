package dev.seance.core.probe;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import dev.seance.core.CobcAvailability;

/**
 * Documents why the Validator rejects a division by a possibly-zero value inside a condition: with a
 * zero divisor GnuCOBOL's answers contradict each other. Runs the probes with the local cobc.
 */
@Tag("cobc")
class DivisionInConditionCobcTest {

    @BeforeEach
    void requireCobc() {
        CobcAvailability.assumeCobc();
    }

    private static String run(String probe) throws Exception {
        String source = Files.readString(ProbeFiles.directory().resolve(probe + ".cbl"), StandardCharsets.ISO_8859_1);
        CobcRun.Outcome outcome = CobcRun.run(source, new byte[0]);
        assertThat(outcome.compiled()).isTrue();
        return outcome.stdout();
    }

    @Test
    void aQuotientByZeroIsTreatedAsAPositiveNonZeroValue() throws Exception {
        String out = run("N20-divide-in-condition");
        assertThat(out).contains("GT TRUE", "EQ FALSE", "NOT-GT FALSE");
    }

    @Test
    void theSameQuotientMultipliedByMinusOneIsNotNegative() throws Exception {
        String out = run("N20d-divide-zero-arith");
        // 1 / Z > -5 and 3 / Z > 1 / Z hold, yet 1 / Z * -1 < 0 does not, and 1 / Z - 1 / Z = 0 is false.
        assertThat(out).contains("GT-NEG TRUE", "Q-GT-Q TRUE", "Q-MINUS-Q FALSE", "Q-TIMES-0 TRUE",
                "Q-TIMES-NEG FALSE");
    }

    @Test
    void theDivisionIsInconsistentSoTheTranslatorRejectsIt() throws Exception {
        String out = run("N20c-divide-zero-more");
        // 1 / Z is positive and not zero, -1 / Z is negative, 0 / Z is zero: it behaves like its dividend.
        assertThat(out).contains("POSITIVE TRUE", "ZERO FALSE", "NEG-LT TRUE", "ZERO-EQ TRUE", "FIVE-EQ FALSE");
        // ... but a COMPUTE with the same division leaves its field unchanged, a different rule.
        assertThat(out).contains("COMPUTE-PLUS [42]");
    }
}
