package dev.seance.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.CobcAvailability;
import dev.seance.core.Seance;
import dev.seance.core.TieredTries;
import dev.seance.core.TranslationResult;
import dev.seance.runtime.CobolNumeric;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tag;

/**
 * Feature: equivalence-checker. Both sessions stop programs that never end or never stop printing, within the
 * limits of tech.md. Needs cobc; the byte-equality of the cut output is checked on Linux only, because the
 * Windows build of GnuCOBOL writes CR LF.
 */
@Tag("cobc")
@Tag("slow")
class RunSessionProperties {

    private static final Duration T = Duration.ofSeconds(2);
    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase().contains("win");

    private static final String HEADER = "       IDENTIFICATION DIVISION.\n       PROGRAM-ID. GENERATED.\n"
            + "       DATA DIVISION.\n       WORKING-STORAGE SECTION.\n"
            + "       77 A PIC 9(3) VALUE 7.\n       77 B PIC S9(5)V99 VALUE 1.5.\n"
            + "       77 C PIC X(5) VALUE 'HELLO'.\n       77 K PIC 9(18) VALUE 0.\n"
            + "       PROCEDURE DIVISION.\n";

    // ---- program generators ----

    record Looping(boolean acceptBefore, boolean acceptAfter, String until, List<String> arithmetic,
                            boolean cappedDisplay) {
        String source() {
            StringBuilder sb = new StringBuilder(HEADER);
            if (acceptBefore) {
                sb.append("           ACCEPT A.\n           ACCEPT C.\n");
            }
            sb.append("           PERFORM UNTIL ").append(until).append('\n');
            sb.append("               ADD 1 TO K\n");
            for (String statement : arithmetic) {
                sb.append("               ").append(statement).append('\n');
            }
            if (cappedDisplay) {
                sb.append("               IF K < 4\n                   DISPLAY 'LOOPING ' K\n               END-IF\n");
            }
            sb.append("           END-PERFORM.\n");
            if (acceptAfter) {
                sb.append("           ACCEPT B.\n");
            }
            sb.append("           STOP RUN.\n");
            return sb.toString();
        }
    }

    @Provide
    Arbitrary<Looping> loopingPrograms() {
        return looping();
    }

    static Arbitrary<Looping> looping() {
        Arbitrary<String> until = Arbitraries.of("1 = 2", "A > 999", "ZERO > 5", "K < 0");
        Arbitrary<List<String>> arithmetic = Arbitraries.of(
                "ADD 3 TO A", "SUBTRACT 1 FROM A", "MULTIPLY 2 BY B", "COMPUTE B = B / 3 + 1",
                "COMPUTE A = A * 2 + 1", "MOVE A TO B", "ADD B TO A").list().ofMaxSize(4);
        return Combinators.combine(Arbitraries.of(true, false), Arbitraries.of(true, false), until, arithmetic,
                Arbitraries.of(true, false)).as(Looping::new);
    }

    record Printing(List<String> operands, boolean noAdvancing) {
        String source() {
            StringBuilder sb = new StringBuilder(HEADER);
            sb.append("           PERFORM UNTIL 1 = 2\n               DISPLAY");
            operands.forEach(o -> sb.append(' ').append(o));
            sb.append(noAdvancing ? " WITH NO ADVANCING" : "").append("\n           END-PERFORM.\n");
            sb.append("           STOP RUN.\n");
            return sb.toString();
        }
    }

    @Provide
    Arbitrary<Printing> printingPrograms() {
        return printing();
    }

    static Arbitrary<Printing> printing() {
        Arbitrary<List<String>> operands = Arbitraries.of("'LIT'", "A", "B", "C", "ZERO", "SPACES", "12.50", "K")
                .list().ofMinSize(1).ofMaxSize(4);
        return Combinators.combine(operands, Arbitraries.of(true, false)).as(Printing::new);
    }

    // ---- both sessions on one program ----

    private static Path runtimeEntry() throws URISyntaxException {
        return Path.of(CobolNumeric.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    private record Pair(RunSession cobol, RunSession java) {
    }

    private static Pair open(VerificationContext ctx, String source) throws URISyntaxException {
        TranslationResult translation = Seance.translate(source);
        Preparation cobol = new CobcRunner().prepare(source, ctx, Duration.ofSeconds(30));
        Preparation java = new JavaRunner(runtimeEntry()).prepare(translation.className(), translation.javaSource(),
                ctx, Duration.ofSeconds(30));
        assertThat(cobol).as("cobc accepts the generated program").isInstanceOf(Preparation.Ready.class);
        assertThat(java).as("javac accepts the generated Java").isInstanceOf(Preparation.Ready.class);
        return new Pair(((Preparation.Ready) cobol).session(), ((Preparation.Ready) java).session());
    }

    private static TestInput input(int lines) {
        List<String> values = new ArrayList<>();
        for (int i = 0; i < lines; i++) {
            values.add(i % 2 == 0 ? "5" : "AB");
        }
        return new TestInput(values);
    }

    private static void assertAllDead(VerificationContext ctx) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos();
        List<Long> alive;
        do {
            alive = ctx.startedPids().stream()
                    .filter(pid -> ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)).toList();
            if (!alive.isEmpty()) {
                Thread.sleep(50);
            }
        } while (!alive.isEmpty() && System.nanoTime() < deadline);
        assertThat(alive).as("processes still alive").isEmpty();
    }

    /** Feature: equivalence-checker, Property 9: Endless loops time out. */
    @Property
    @TieredTries(3)
    void endlessLoopsTimeOut(@ForAll("loopingPrograms") Looping program) throws Exception {
        CobcAvailability.assumeCobc();
        try (VerificationContext ctx = VerificationContext.open(new ProcessLauncher())) {
            Pair pair = open(ctx, program.source());
            try {
                for (RunSession session : List.of(pair.cobol(), pair.java())) {
                    long start = System.nanoTime();
                    RunOutcome outcome = session.run(input(2), T);
                    Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
                    assertThat(outcome.kind()).as(program.source()).isEqualTo(OutcomeKind.TIMEOUT);
                    assertThat(elapsed).isLessThan(T.plusSeconds(2));
                }
            } finally {
                pair.java().close();
                pair.cobol().close();
            }
            assertAllDead(ctx);
        }
    }

    /** Feature: equivalence-checker, Property 10: Endless output is cut at the cap. */
    @Property
    @TieredTries(10)
    void endlessOutputIsCutAtTheCap(@ForAll("printingPrograms") Printing program) throws Exception {
        CobcAvailability.assumeCobc();
        try (VerificationContext ctx = VerificationContext.open(new ProcessLauncher())) {
            Pair pair = open(ctx, program.source());
            try {
                RunOutcome cobol = pair.cobol().run(input(0), VerifySupport.PROPERTY_RUN_TIMEOUT);
                RunOutcome java = pair.java().run(input(0), VerifySupport.PROPERTY_RUN_TIMEOUT);
                assertThat(cobol.kind()).as(program.source()).isEqualTo(OutcomeKind.OUTPUT_LIMIT);
                assertThat(java.kind()).as(program.source()).isEqualTo(OutcomeKind.OUTPUT_LIMIT);
                assertThat(cobol.stdout()).hasSize(64 * 1024);
                assertThat(java.stdout()).hasSize(64 * 1024);
                if (!WINDOWS || program.noAdvancing()) {
                    assertThat(cobol.stdout()).isEqualTo(java.stdout());
                }
            } finally {
                pair.java().close();
                pair.cobol().close();
            }
            assertAllDead(ctx);
        }
    }
}
