package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.ast.AlphanumericPic;
import dev.seance.core.ast.NumericPic;
import dev.seance.core.ast.TypedPic;
import dev.seance.core.CobcAvailability;
import dev.seance.core.Seance;
import dev.seance.core.TieredTries;
import dev.seance.core.TranslationResult;
import dev.seance.core.parser.FrontEnd;
import dev.seance.core.samples.SampleFiles;
import dev.seance.core.semantic.Validator;
import dev.seance.core.verify.JavaMutator.Mutant;
import dev.seance.core.verify.JavaMutator.Operator;
import java.nio.file.Path;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.Assumptions;
import net.jqwik.api.Tag;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;

/** Feature: equivalence-checker. Shrink candidates and the search, without cobc. */
class ShrinkerProperties {

    @Provide
    Arbitrary<InputSchema> schemas() {
        Arbitrary<TypedPic> numeric = Combinators.combine(Arbitraries.integers().between(0, 9),
                Arbitraries.integers().between(0, 9), Arbitraries.of(true, false))
                .as(Tuple::of).filter(t -> t.get1() + t.get2() >= 1)
                .map(t -> (TypedPic) new NumericPic(t.get1(), t.get2(), t.get3()));
        Arbitrary<TypedPic> alnum = Arbitraries.integers().between(1, 40).map(n -> (TypedPic) new AlphanumericPic(n));
        Arbitrary<TypedPic> pic = Arbitraries.frequencyOf(Tuple.of(3, numeric), Tuple.of(1, alnum));
        return Combinators.combine(pic, Arbitraries.of(true, false)).as(Tuple::of).list().ofMinSize(1).ofMaxSize(5)
                .map(list -> {
                    List<SchemaEntry> entries = new ArrayList<>();
                    for (int i = 0; i < list.size(); i++) {
                        entries.add(new SchemaEntry(i, "T" + i, list.get(i).get1(), 10 + i, list.get(i).get2(), false));
                    }
                    return new InputSchema(entries);
                });
    }

    private static boolean isNumericNonZero(String line) {
        String text = line.replace("-.", "-0.").replaceFirst("^\\.", "0.");
        return new BigDecimal(text).signum() != 0;
    }

    /** Feature: equivalence-checker, Property 13: Shrink candidates are valid and smaller. */
    @Property(tries = 100)
    void candidatesAreValidSmallerAndNonzeroForDivisors(@ForAll("schemas") InputSchema schema, @ForAll long seed) {
        TestInput input = new InputGenerator(0).generate(schema, seed, 0);
        for (int j = 0; j < input.lines().size(); j++) {
            SchemaEntry entry = schema.entryForLine(j);
            String line = input.lines().get(j);
            List<String> candidates = Shrinker.candidates(entry, line);
            if (entry.fractionOnly()) {
                assertThat(candidates).isEmpty();
                continue;
            }
            BigInteger measure = Shrinker.lineMeasure(entry, line);
            for (String candidate : candidates) {
                assertThat(LineValidity.isValid(entry, candidate)).as("candidate '%s' for '%s'", candidate, line).isTrue();
                assertThat(Shrinker.lineMeasure(entry, candidate)).isLessThan(measure);
                if (entry.divisorTarget() && entry.pic() instanceof NumericPic) {
                    assertThat(isNumericNonZero(candidate)).as("divisor candidate '%s'", candidate).isTrue();
                }
            }
        }
    }

    /** Feature: equivalence-checker, Property 13: the search with a random monotone predicate. */
    @Property(tries = 100)
    void theSearchKeepsAFailingInputThatIsNotLarger(@ForAll("schemas") InputSchema schema, @ForAll long seed,
                                                    @ForAll long thresholdSeed) {
        TestInput start = new InputGenerator(0).generate(schema, seed, 0);
        BigInteger startMeasure = Shrinker.measure(schema, start);
        // Monotone: an input fails when its measure is at least the threshold, and the start always fails.
        BigInteger threshold = startMeasure.signum() == 0 ? BigInteger.ZERO
                : startMeasure.multiply(BigInteger.valueOf(Math.floorMod(thresholdSeed, 1000L)))
                        .divide(BigInteger.valueOf(1000));
        Shrinker.BothRunner runner = (input, timeout) -> {
            boolean fails = Shrinker.measure(schema, input).compareTo(threshold) >= 0;
            return Optional.of(new Shrinker.Pair(new RunOutcome(OutcomeKind.COMPLETED, "A"),
                    new RunOutcome(OutcomeKind.COMPLETED, fails ? "B" : "A")));
        };
        Shrinker.ShrinkResult result = new Shrinker(schema, Duration.ofMillis(100), Duration.ofSeconds(5))
                .shrink(start, runner);

        TestInput best = result.best();
        assertThat(Shrinker.measure(schema, best)).isGreaterThanOrEqualTo(threshold)
                .isLessThanOrEqualTo(startMeasure);
        assertThat(best.lines()).hasSameSizeAs(start.lines());
        for (int j = 0; j < best.lines().size(); j++) {
            SchemaEntry entry = schema.entryForLine(j);
            assertThat(LineValidity.isValid(entry, best.lines().get(j))).isTrue();
            if (entry.fractionOnly()) {
                assertThat(best.lines().get(j)).isEmpty();
            }
        }
        // With a threshold close to the start the last steps go one unit at a time, so the budget may end the search.
        assertThat(result.candidatesAccepted()).isLessThanOrEqualTo(result.candidatesTried());
    }

    // ---- Property 12: shrunk mutant inputs still fail ----

    @Provide
    Arbitrary<Path> samples() {
        return Arbitraries.of(VerifySupport.samples());
    }

    /** Feature: equivalence-checker, Property 12: Shrunk mutant inputs still fail. */
    @Property(maxDiscardRatio = 100)
    @TieredTries(3)
    @Tag("cobc")
    @Tag("slow")
    void shrunkMutantInputsStillFail(@ForAll("samples") Path sample, @ForAll Operator operator,
                                     @ForAll @IntRange(min = 0, max = 10_000) int site, @ForAll long seed)
            throws Exception {
        CobcAvailability.assumeCobc();
        String source = SampleFiles.read(sample);
        TranslationResult translation = Seance.translate(source);
        List<Mutant> mutants = JavaMutator.mutants(translation.javaSource(), operator);
        Assumptions.assumeFalse(mutants.isEmpty());
        Mutant mutant = mutants.get(site % mutants.size());
        VerifyOptions options = VerifySupport.propertyOptions().withSeed(seed);
        InputSchema schema = new InputGenerator().schema(new Validator().validate(new FrontEnd().parse(source)));

        VerificationReport report;
        try (VerifySupport.CompiledCobol cobol = new VerifySupport.CompiledCobol(source)) {
            report = VerifySupport.checker(cobol, Duration.ofSeconds(5)).check(source, translation.className(),
                    mutant.source(), options, seed);
        }
        Assumptions.assumeTrue(report.verdict() == Verdict.FAILED && !report.failures().isEmpty(),
                "the mutant was not detected");
        ShrunkFailure shrunk = report.shrunk().orElseThrow();
        TestInput shrunkInput = new TestInput(shrunk.detail().input());
        TestInput original = new TestInput(report.failures().get(0).input());

        for (int j = 0; j < shrunkInput.lines().size(); j++) {
            SchemaEntry entry = schema.entryForLine(j);
            String line = shrunkInput.lines().get(j);
            assertThat(LineValidity.isValid(entry, line)).as("shrunk line %d '%s'", j, line).isTrue();
            if (entry.fractionOnly()) {
                assertThat(line).isEmpty();
            } else if (entry.divisorTarget() && entry.pic() instanceof NumericPic) {
                assertThat(isNumericNonZero(line)).as("divisor line '%s'", line).isTrue();
            }
        }
        assertThat(Shrinker.measure(schema, shrunkInput)).isLessThanOrEqualTo(Shrinker.measure(schema, original));

        // Run the shrunk input again through fresh sessions: it must still mismatch.
        try (VerificationContext ctx = VerificationContext.open(new ProcessLauncher())) {
            Preparation cobolPrep = Verifier.defaultCobc().prepare(source, ctx, Duration.ofSeconds(30));
            Preparation javaPrep = new JavaRunner(VerifySupport.runtimeEntry()).prepare(translation.className(),
                    mutant.source(), ctx, Duration.ofSeconds(30));
            try (RunSession cobol = ((Preparation.Ready) cobolPrep).session();
                    RunSession java = ((Preparation.Ready) javaPrep).session()) {
                RunOutcome expected = cobol.run(shrunkInput, VerifySupport.PROPERTY_RUN_TIMEOUT);
                RunOutcome actual = java.run(shrunkInput, VerifySupport.PROPERTY_RUN_TIMEOUT);
                assertThat(RunComparator.compare(expected, actual).kind())
                        .as("shrunk input %s on mutant %s", shrunkInput.lines(), mutant.description())
                        .isEqualTo(ComparisonKind.MISMATCH);
            }
        }
    }
}