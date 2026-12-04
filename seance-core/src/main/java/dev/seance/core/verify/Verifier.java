package dev.seance.core.verify;

import dev.seance.core.ParseException;
import dev.seance.core.Seance;
import dev.seance.core.TranslationResult;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The verification facade: size limit, translation, tool checks, the concurrency limit, then the
 * {@link EquivalenceChecker}. Behind {@code Seance.verify}.
 */
public final class Verifier {

    public static final int MAX_SOURCE_BYTES = 50 * 1024;
    static final String BUSY_MESSAGE = "S\u00e9ance is busy verifying other programs; try again in a few seconds";

    /** JVM-wide: at most 2 verifications run at the same time. */
    private static final Semaphore PERMITS = new Semaphore(2);
    private static final Logger LOG = LoggerFactory.getLogger(Verifier.class);
    private static CobcRunner defaultCobc;

    private final Path runtimeEntry;
    private final boolean fromEnvironment;
    private final CobcRunner cobc;
    private final Semaphore permits;
    private final ProcessLauncher launcher;
    private final Consumer<VerificationContext> afterClose;

    /** @param runtimeEntry the seance-runtime jar or classes directory */
    public Verifier(Path runtimeEntry, CobcRunner cobc) {
        this(runtimeEntry, false, cobc, PERMITS, new ProcessLauncher(), ctx -> { });
    }

    /** For tests: another semaphore, a spying launcher and a hook that runs after the context closed. */
    Verifier(Path runtimeEntry, CobcRunner cobc, Semaphore permits, ProcessLauncher launcher,
             Consumer<VerificationContext> afterClose) {
        this(runtimeEntry, false, cobc, permits, launcher, afterClose);
    }

    private Verifier(Path runtimeEntry, boolean fromEnvironment, CobcRunner cobc, Semaphore permits,
                     ProcessLauncher launcher, Consumer<VerificationContext> afterClose) {
        this.runtimeEntry = runtimeEntry;
        this.fromEnvironment = fromEnvironment;
        this.cobc = cobc;
        this.permits = permits;
        this.launcher = launcher;
        this.afterClose = afterClose;
    }

    /** A verifier that takes the runtime from the environment variable {@code SEANCE_RUNTIME_JAR}, read now. */
    public static Verifier fromEnvironment() {
        String value = System.getenv("SEANCE_RUNTIME_JAR");
        Path entry = value == null || value.isBlank() ? null : Path.of(value);
        return new Verifier(entry, true, defaultCobc(), PERMITS, new ProcessLauncher(), ctx -> { });
    }

    /** One lazily created runner, so the cached cobc status is shared JVM-wide. */
    public static synchronized CobcRunner defaultCobc() {
        if (defaultCobc == null) {
            defaultCobc = new CobcRunner();
        }
        return defaultCobc;
    }

    /**
     * @throws dev.seance.core.ParseException              for malformed source or source over 50 KB
     * @throws dev.seance.core.UnsupportedFeatureException for a construct outside the supported subset
     * @throws dev.seance.core.TranslationException        when translation fails
     */
    public VerificationReport verify(String cobolSource, VerifyOptions options) {
        return verify(cobolSource, options, TranslationResult::javaSource);
    }

    /**
     * Verifies a single-site mutant of this program's own translation ("Haunt the Java"). Every step of
     * {@link #verify} runs in the same order (size limit, translation, cobc and runtime checks, the permits);
     * the mutant only replaces the Java that is compiled and run. No method of the core accepts other Java text.
     *
     * @throws IllegalArgumentException when {@code mutant} is not one of {@link JavaMutator#all} of this
     *                                  program's translation; checked before cobc is touched
     * @throws dev.seance.core.SeanceException as {@link #verify}
     */
    public VerificationReport verifyMutant(String cobolSource, VerifyOptions options, JavaMutator.Mutant mutant) {
        Objects.requireNonNull(mutant, "mutant");
        return verify(cobolSource, options, translation -> {
            if (!JavaMutator.all(translation.javaSource()).contains(mutant)) {
                throw new IllegalArgumentException("not a mutant of this program's translation");
            }
            return mutant.source();
        });
    }

    private VerificationReport verify(String cobolSource, VerifyOptions options,
                                      Function<TranslationResult, String> javaOf) {
        long start = System.nanoTime();
        int bytes = cobolSource.getBytes(StandardCharsets.UTF_8).length;
        if (bytes > MAX_SOURCE_BYTES) {
            throw new ParseException("Source is larger than the 50 KB limit (" + bytes + " bytes)", 1, 1);
        }
        TranslationResult translation = Seance.translate(cobolSource);
        String javaSource = javaOf.apply(translation);
        long seed = options.seed().orElseGet(() -> ThreadLocalRandom.current().nextLong());

        CobcStatus status = cobc.status();
        if (!status.available()) {
            return early(Verdict.UNAVAILABLE, status.message(), options, seed, Optional.empty(), start);
        }
        if (runtimeEntry == null || !Files.exists(runtimeEntry)) {
            return early(Verdict.UNAVAILABLE, runtimeMessage(), options, seed, status.version(), start);
        }
        if (!permits.tryAcquire()) {
            return early(Verdict.BUSY, BUSY_MESSAGE, options, seed, status.version(), start);
        }
        try {
            EquivalenceChecker checker = new EquivalenceChecker(cobc::prepare,
                    new JavaRunner(runtimeEntry, launcher, Path.of(System.getProperty("java.home")))::prepare,
                    new InputGenerator(), launcher, () -> cobc.status().version(), Duration.ofSeconds(5),
                    afterClose);
            VerificationReport report = checker.check(cobolSource, translation.className(), javaSource, options,
                    seed);
            LOG.info("verified {}: {} ({} of {} runs, seed {}, {} ms)", translation.className(), report.verdict(),
                    report.runsExecuted(), report.runsRequested(), seed, report.timings().totalMillis());
            return report;
        } finally {
            permits.release();
        }
    }

    private String runtimeMessage() {
        if (runtimeEntry == null) {
            return "Runtime not found: SEANCE_RUNTIME_JAR is not set";
        }
        if (fromEnvironment) {
            return "Runtime not found: SEANCE_RUNTIME_JAR points to " + runtimeEntry + ", which does not exist";
        }
        return "Runtime not found: " + runtimeEntry + " does not exist";
    }

    private static VerificationReport early(Verdict verdict, String message, VerifyOptions options, long seed,
                                            Optional<String> cobcVersion, long startNanos) {
        long millis = (System.nanoTime() - startNanos) / 1_000_000;
        return new VerificationReport(verdict, message, options.runs(), 0, 0, 0, 0, seed, cobcVersion,
                new Timings(0, 0, 0, 0, 0, millis), List.of(), Optional.empty(), Optional.empty());
    }
}