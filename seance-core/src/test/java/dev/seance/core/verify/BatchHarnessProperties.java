package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.Seance;
import dev.seance.core.TranslationResult;
import dev.seance.core.ast.Program;
import dev.seance.core.gen.ProgramArbitraries;
import dev.seance.core.parser.FrontEnd;
import dev.seance.core.print.CobolPrinter;
import dev.seance.core.samples.SampleFiles;
import dev.seance.core.semantic.Validator;
import dev.seance.core.translate.CompilationResult;
import dev.seance.core.translate.JavaCompilation;
import dev.seance.runtime.CobolNumeric;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.lifecycle.AfterContainer;
import net.jqwik.api.lifecycle.BeforeContainer;
import net.jqwik.api.Tag;

/**
 * Feature: equivalence-checker. A program run in a long-lived Batch_Child gives the same outcome the second
 * time and in a fresh Batch_Child: no static state of the program or of CobolIO survives a run.
 */
@Tag("slow")
class BatchHarnessProperties {

    /** Picks the pool: a program that does not finish its first input in 5 s is left out. */
    private static final Duration POOL_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration T = VerifySupport.PROPERTY_RUN_TIMEOUT;
    private static final int GENERATED = 20;

    private record PoolProgram(String name, String className, Path classesDir, InputSchema schema) {
    }

    private static VerificationContext ctx;
    private static Path runtimeEntry;
    private static final List<PoolProgram> POOL = new ArrayList<>();
    private static final List<RunSession> LONG_LIVED = new ArrayList<>();

    @BeforeContainer
    static void compilePool() throws URISyntaxException {
        runtimeEntry = Path.of(CobolNumeric.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        ctx = VerificationContext.open(new ProcessLauncher());
        InputGenerator generator = new InputGenerator();
        for (Path sample : SampleFiles.cblFiles()) {
            add(sample.getFileName().toString(), SampleFiles.read(sample), generator);
        }
        int generated = 0;
        for (long seed = 1; generated < GENERATED && seed < 400; seed++) {
            Program program = ProgramArbitraries.program(seed);
            String source = new CobolPrinter().print(program);
            if (add("generated-" + seed, source, generator)) {
                generated++;
            }
        }
        assertThat(generated).as("generated programs in the pool").isEqualTo(GENERATED);
    }

    /** Adds a program to the pool unless it does not translate, compile, or finish quickly on its first input. */
    private static boolean add(String name, String source, InputGenerator generator) {
        try {
            TranslationResult translation = Seance.translate(source);
            CompilationResult compiled = new JavaCompilation(runtimeEntry).compile(translation.className(),
                    translation.javaSource());
            ctx.register((AutoCloseable) compiled);
            if (!compiled.success()) {
                return false;
            }
            InputSchema schema = generator.schema(new Validator().validate(new FrontEnd().parse(source)));
            RunSession session = newSession(compiled.outputDirectory(), translation.className());
            RunOutcome first = session.run(generator.generate(schema, 1L, 0), POOL_TIMEOUT);
            if (first.kind() == OutcomeKind.TIMEOUT || first.kind() == OutcomeKind.OUTPUT_LIMIT) {
                session.close();
                return false;
            }
            POOL.add(new PoolProgram(name, translation.className(), compiled.outputDirectory(), schema));
            LONG_LIVED.add(session);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static JavaSession newSession(Path classesDir, String className) {
        return new JavaSession(ctx, new ProcessLauncher(), Path.of(System.getProperty("java.home")), runtimeEntry,
                classesDir, className);
    }

    @AfterContainer
    static void closePool() {
        LONG_LIVED.forEach(RunSession::close);
        LONG_LIVED.clear();
        POOL.clear();
        if (ctx != null) {
            ctx.close();
        }
    }

    /** Feature: equivalence-checker, Property 8: Harness runs are isolated. */
    @Property(tries = 100)
    void harnessRunsAreIsolated(@ForAll @IntRange(min = 0, max = 1000) int index, @ForAll long seed) {
        int slot = index % POOL.size();
        PoolProgram program = POOL.get(slot);
        TestInput input = new InputGenerator().generate(program.schema(), seed, 0);

        RunSession longLived = LONG_LIVED.get(slot);
        RunOutcome first = longLived.run(input, T);
        RunOutcome second = longLived.run(input, T);
        RunOutcome fresh;
        RunSession freshSession = newSession(program.classesDir(), program.className());
        try {
            fresh = freshSession.run(input, T);
        } finally {
            freshSession.close();
        }
        assertThat(second).as("%s: second run in the same child", program.name()).isEqualTo(first);
        assertThat(fresh).as("%s: fresh child", program.name()).isEqualTo(first);
    }
}