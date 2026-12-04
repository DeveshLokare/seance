package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/** Feature: equivalence-checker. The comparison table and the normalization. */
class RunComparatorProperties {

    @Provide
    Arbitrary<String> outputs() {
        // CRLF, a lone CR, trailing spaces and case differences are the interesting characters.
        return Arbitraries.of('A', 'a', 'B', ' ', '\n', '\r', '1', '\u00e9', '\u0000')
                .list().ofMaxSize(24).map(chars -> {
                    StringBuilder sb = new StringBuilder();
                    chars.forEach(sb::append);
                    return sb.toString();
                });
    }

    private static ComparisonKind expected(OutcomeKind a, OutcomeKind b, boolean equal) {
        if (a != b) {
            return ComparisonKind.MISMATCH;
        }
        return switch (a) {
            case TIMEOUT -> ComparisonKind.INCONCLUSIVE;
            case OUTPUT_LIMIT -> equal ? ComparisonKind.INCONCLUSIVE : ComparisonKind.MISMATCH;
            case COMPLETED, CRASHED -> equal ? ComparisonKind.MATCH : ComparisonKind.MISMATCH;
        };
    }

    /** A byte-wise reference: a CR directly followed by LF is dropped, every other byte stays. */
    private static byte[] referenceNormalize(byte[] in) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int i = 0;
        while (i < in.length) {
            if (in[i] == 13 && i + 1 < in.length && in[i + 1] == 10) {
                out.write(10);
                i += 2;
            } else {
                out.write(in[i]);
                i++;
            }
        }
        return out.toByteArray();
    }

    /** Feature: equivalence-checker, Property 16: Comparison follows the table. */
    @Property(tries = 100)
    void comparisonFollowsTheTable(@ForAll OutcomeKind a, @ForAll OutcomeKind b, @ForAll("outputs") String x,
                                   @ForAll("outputs") String y) {
        RunComparison comparison = RunComparator.compare(new RunOutcome(a, x), new RunOutcome(b, y));
        boolean equal = RunComparator.normalize(x).equals(RunComparator.normalize(y));
        assertThat(comparison.kind()).isEqualTo(expected(a, b, equal));
        assertThat(comparison.firstDifferenceLine().isPresent()).isEqualTo(!equal);
    }

    /** Feature: equivalence-checker, Property 16: normalize equals the byte-wise reference. */
    @Property(tries = 100)
    void normalizeEqualsTheReference(@ForAll("outputs") String x) {
        byte[] bytes = x.getBytes(StandardCharsets.ISO_8859_1);
        assertThat(RunComparator.normalize(bytes)).isEqualTo(referenceNormalize(bytes));
        assertThat(RunComparator.normalize(x).getBytes(StandardCharsets.ISO_8859_1))
                .isEqualTo(referenceNormalize(bytes));
    }

    /**
     * Feature: equivalence-checker, Property 16: normalize is idempotent. It replaces each CR LF pair once, so
     * the one exception is a CR run before LF: the first pass leaves "CR LF" behind (see the example below).
     */
    @Property(tries = 100)
    void normalizeIsIdempotentWithoutDoubledCarriageReturns(@ForAll("outputs") String x) {
        if (x.contains("\r\r")) {
            return;
        }
        String once = RunComparator.normalize(x);
        assertThat(RunComparator.normalize(once)).isEqualTo(once);
    }

    @Example
    void aDoubledCarriageReturnLosesOnlyTheCrLfPair() {
        assertThat(RunComparator.normalize("a\r\r\nb")).isEqualTo("a\r\nb");
    }

    /** Feature: equivalence-checker, Property 16: the first difference line is where the outputs first differ. */
    @Property(tries = 100)
    void theFirstDifferenceLineIsTheFirstLineThatDiffers(@ForAll("outputs") String x, @ForAll("outputs") String y) {
        RunComparison comparison = RunComparator.compare(new RunOutcome(OutcomeKind.COMPLETED, x),
                new RunOutcome(OutcomeKind.COMPLETED, y));
        String[] a = RunComparator.normalize(x).split("\n", -1);
        String[] b = RunComparator.normalize(y).split("\n", -1);
        if (comparison.firstDifferenceLine().isEmpty()) {
            assertThat(a).isEqualTo(b);
            return;
        }
        int line = comparison.firstDifferenceLine().getAsInt();
        assertThat(line).isBetween(1, Math.max(a.length, b.length));
        for (int i = 0; i < line - 1; i++) {
            assertThat(a[i]).isEqualTo(b[i]);
        }
        boolean aHas = line <= a.length;
        boolean bHas = line <= b.length;
        assertThat(!aHas || !bHas || !a[line - 1].equals(b[line - 1])).isTrue();
    }
}
