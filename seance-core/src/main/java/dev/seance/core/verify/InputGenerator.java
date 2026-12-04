package dev.seance.core.verify;

import dev.seance.core.ast.AlphanumericPic;
import dev.seance.core.ast.NumericPic;
import dev.seance.core.ast.Program;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Builds the Input_Schema of a program and produces seeded, reproducible Test_Inputs from it. Input {@code k}
 * is a function of (seed, schema, k) only, so one failing run can be regenerated alone.
 */
public final class InputGenerator {

    public static final int DEFAULT_LOOP_BUDGET = 10;
    public static final int MAX_LOOP_BUDGET = 100;

    private static final long GOLDEN_GAMMA = 0x9E3779B97F4A7C15L;
    /** Separates the literal-choice stream of a run from its main stream. */
    private static final long LITERAL_SALT = 0x5DEECE66DL;

    private final int loopBudget;

    public InputGenerator() {
        this(DEFAULT_LOOP_BUDGET);
    }

    /** @param loopBudget extra schema cycles for a program with a Repeatable_Accept, 0 to 100 */
    public InputGenerator(int loopBudget) {
        if (loopBudget < 0 || loopBudget > MAX_LOOP_BUDGET) {
            throw new IllegalArgumentException("loop budget must be between 0 and " + MAX_LOOP_BUDGET
                    + ", got " + loopBudget);
        }
        this.loopBudget = loopBudget;
    }

    public InputSchema schema(Program validated) {
        return SchemaBuilder.build(validated);
    }

    public TestInput generate(InputSchema schema, long seed, int runIndex) {
        return generate(schema, seed, runIndex, domains(schema));
    }

    /** Inputs 0 to {@code runs - 1}. Named apart from {@link #generate(InputSchema, long, int)}, which has the same parameter types. */
    public List<TestInput> generateAll(InputSchema schema, long seed, int runs) {
        List<Object> domains = domains(schema);
        List<TestInput> inputs = new ArrayList<>(runs);
        for (int k = 0; k < runs; k++) {
            inputs.add(generate(schema, seed, k, domains));
        }
        return inputs;
    }

    private TestInput generate(InputSchema schema, long seed, int runIndex, List<Object> domains) {
        List<SchemaEntry> entries = schema.entries();
        if (entries.isEmpty()) {
            return new TestInput(List.of());
        }
        Random random = new Random(mix(seed + GOLDEN_GAMMA * (runIndex + 1L)));
        // A second stream for the literal choices: the main stream, and so every line of a target without
        // literals, is the same as before literals were added.
        Random literalRandom = new Random(mix((seed ^ LITERAL_SALT) + GOLDEN_GAMMA * (runIndex + 1L)));
        int cycles = 1 + (schema.hasRepeatable() ? loopBudget : 0);
        List<String> lines = new ArrayList<>(entries.size() * cycles);
        for (int cycle = 0; cycle < cycles; cycle++) {
            // Coverage: in the first cycle, input k uses literal k of each target, so with runs >= the number of
            // literals every literal appears in some run.
            int forced = cycle == 0 ? runIndex : -1;
            for (int e = 0; e < entries.size(); e++) {
                lines.add(line(entries.get(e), domains.get(e), random, literalRandom, forced));
            }
        }
        return new TestInput(lines);
    }

    private static String line(SchemaEntry entry, Object domain, Random random, Random literalRandom, int forced) {
        if (entry.fractionOnly()) {
            return "";
        }
        return switch (domain) {
            case NumericDomain n -> n.line(random);
            case AlphanumericDomain a -> a.line(random, literalRandom, forced);
            default -> throw new IllegalStateException("no domain for " + entry);
        };
    }

    /** One domain per entry; {@code null}-free: a fraction-only entry gets a placeholder that is never used. */
    private static List<Object> domains(InputSchema schema) {
        List<Object> domains = new ArrayList<>();
        for (SchemaEntry entry : schema.entries()) {
            domains.add(switch (entry.pic()) {
                case AlphanumericPic a -> new AlphanumericDomain(a.length(), schema.literalsFor(entry.targetName()));
                case NumericPic n when n.intDigits() == 0 -> "fraction-only";
                case NumericPic n -> new NumericDomain(n, entry.divisorTarget(), schema.constants());
            });
        }
        return domains;
    }

    /** The SplitMix64 finalizer. */
    static long mix(long value) {
        long z = value;
        z ^= z >>> 30;
        z *= 0xBF58476D1CE4E5B9L;
        z ^= z >>> 27;
        z *= 0x94D049BB133111EBL;
        z ^= z >>> 31;
        return z;
    }
}