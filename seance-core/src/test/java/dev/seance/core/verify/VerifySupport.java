package dev.seance.core.verify;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import dev.seance.runtime.CobolNumeric;

/** Test helpers shared by the properties that run real compilers. */
final class VerifySupport {

    private VerifySupport() {
    }

    /**
     * Per-run timeout of the properties that run real programs. On a busy CI runner a run that takes well under
     * a second locally can pass 5 s (CI flake, 2026-12-04), so the properties allow 20 s. Production keeps
     * {@link VerifyOptions#DEFAULT_PER_RUN_TIMEOUT}; properties about the timeout itself keep their own limits.
     */
    static final Duration PROPERTY_RUN_TIMEOUT = Duration.ofSeconds(20);

    /** {@link VerifyOptions#defaults()} with {@link #PROPERTY_RUN_TIMEOUT}. */
    static VerifyOptions propertyOptions() {
        return VerifyOptions.defaults().withPerRunTimeout(PROPERTY_RUN_TIMEOUT);
    }

    static Path runtimeEntry() {
        try {
            return Path.of(CobolNumeric.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * A COBOL program compiled once, for checks of many Java variants against the same GnuCOBOL binary. The
     * sessions it hands out ignore {@code close()}, so one binary serves every check; {@link #close()} cleans up.
     */
    static final class CompiledCobol implements AutoCloseable {
        private final VerificationContext ctx = VerificationContext.open(new ProcessLauncher());
        private final Preparation preparation;

        CompiledCobol(String cobolSource) {
            this.preparation = Verifier.defaultCobc().prepare(cobolSource, ctx, Duration.ofSeconds(30));
        }

        CobolPreparer preparer() {
            return (source, checkContext, timeout) -> {
                if (preparation instanceof Preparation.Ready ready) {
                    return new Preparation.Ready(new RunSession() {
                        @Override
                        public RunOutcome run(TestInput input, Duration t) {
                            return ready.session().run(input, t);
                        }

                        @Override
                        public void close() {
                            // The binary is reused by the next check.
                        }
                    });
                }
                return preparation;
            };
        }

        @Override
        public void close() {
            ctx.close();
        }
    }

    /** A checker that reuses {@code cobol} and compiles each Java variant for real. */
    static EquivalenceChecker checker(CompiledCobol cobol, Duration shrinkBudget) {
        JavaRunner java = new JavaRunner(runtimeEntry());
        return new EquivalenceChecker(cobol.preparer(), java::prepare, new InputGenerator(), new ProcessLauncher(),
                () -> Verifier.defaultCobc().status().version(), shrinkBudget);
    }

    /** The checker that compiles both sides every time. */
    static EquivalenceChecker realChecker(Duration shrinkBudget) {
        return new EquivalenceChecker(Verifier.defaultCobc(), new JavaRunner(runtimeEntry()), new InputGenerator(),
                shrinkBudget);
    }

    static List<Path> samples() {
        return dev.seance.core.samples.SampleFiles.cblFiles();
    }

    /** Whether the program has a statement of the given type anywhere (IF branches and inline loops included). */
    static boolean hasStatement(dev.seance.core.ast.Program program, Class<? extends dev.seance.core.ast.Statement> type) {
        if (program.leadingStatements().stream().anyMatch(st -> hasStatement(st, type))) {
            return true;
        }
        return program.paragraphs().stream().flatMap(p -> p.statements().stream()).anyMatch(st -> hasStatement(st, type));
    }

    private static boolean hasStatement(dev.seance.core.ast.Statement statement,
                                        Class<? extends dev.seance.core.ast.Statement> type) {
        if (type.isInstance(statement)) {
            return true;
        }
        if (statement instanceof dev.seance.core.ast.If i) {
            return i.thenBranch().stream().anyMatch(st -> hasStatement(st, type))
                    || i.elseBranch().stream().anyMatch(st -> hasStatement(st, type));
        }
        if (statement instanceof dev.seance.core.ast.Perform p) {
            return p.inlineBody().stream().anyMatch(st -> hasStatement(st, type));
        }
        return false;
    }
}