package dev.seance.core.parser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.Random;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.statistics.Statistics;

import dev.seance.core.SeanceException;
import dev.seance.core.ast.AstEquality;
import dev.seance.core.ast.Program;
import dev.seance.core.gen.ProgramArbitraries;
import dev.seance.core.gen.TextArbitraries;
import dev.seance.core.print.CobolPrinter;
import dev.seance.core.semantic.Validator;
import dev.seance.core.semantic.ValidatorAccess;

class FrontEndProperties {

    private static final Duration BUDGET = Duration.ofSeconds(2);

    @Provide
    Arbitrary<String> texts() {
        return TextArbitraries.arbitraryText();
    }

    @Provide
    Arbitrary<Program> programs() {
        return ProgramArbitraries.arbitraryProgram();
    }

    @Provide
    Arbitrary<Long> seeds() {
        return Arbitraries.longs();
    }

    // Feature: cobol-parser, Property 3: Robustness / totality
    @Property(tries = 300)
    void robustness(@ForAll("texts") String source) {
        String outcome = assertTimeoutPreemptively(BUDGET, () -> {
            String result = checkGuarded(source);
            checkUnguarded(source);
            return result;
        }, () -> "front end + validator exceeded " + BUDGET + " on input of length " + source.length());
        Statistics.label("outcome").collect(outcome);
    }

    /** Returns a label for the outcome (statistics must be collected on the jqwik thread). */
    private static String checkGuarded(String source) {
        try {
            Program p = new FrontEnd().parse(source);
            new Validator().validate(p);
            return "valid program";
        } catch (SeanceException e) {
            assertWellFormed(e);
            // The boundary must not be what made this pass: no foreign throwable anywhere in the chain.
            for (Throwable t = e.getCause(); t != null; t = t.getCause()) {
                assertThat(t).as("internal error hidden behind %s", e).isInstanceOf(SeanceException.class);
            }
            return stage(e);
        }
    }

    /** Without the exception boundaries every failure must still be a SeanceException. */
    private static void checkUnguarded(String source) {
        try {
            Program p = new FrontEnd().parseUnguarded(source);
            ValidatorAccess.validateUnguarded(p);
        } catch (SeanceException e) {
            assertWellFormed(e);
        } catch (Throwable t) {
            throw new AssertionError("non-Seance throwable escaped: " + t, t);
        }
    }

    /** Which pipeline stage rejected the input, for the statistics report. */
    private static String stage(SeanceException e) {
        StackTraceElement[] trace = e.getStackTrace();
        for (StackTraceElement el : trace) {
            String cls = el.getClassName();
            if (cls.contains(".source.")) {
                return "rejected by SourceNormalizer";
            }
            if (cls.contains(".lexer.")) {
                return "rejected by Lexer";
            }
            if (cls.contains(".semantic.")) {
                return "rejected by Validator";
            }
            if (cls.contains(".parser.")) {
                return "rejected by Parser";
            }
        }
        return "rejected (" + e.getClass().getSimpleName() + ")";
    }

    private static void assertWellFormed(SeanceException e) {
        assertThat(e.line()).isGreaterThanOrEqualTo(1);
        assertThat(e.column()).isGreaterThanOrEqualTo(1);
        assertThat(e.getMessage()).isNotBlank();
    }

    // Feature: cobol-parser, Property 4: Comment insensitivity
    @Property(tries = 150)
    void commentInsensitivity(@ForAll("programs") Program ast, @ForAll("seeds") long seed) {
        String text = new CobolPrinter().print(ast);
        String commented = TextArbitraries.insertComments(text, new Random(seed));
        assertThat(AstEquality.equal(new FrontEnd().parse(commented), new FrontEnd().parse(text)))
                .as("with comments:%n%s", commented).isTrue();
    }

    // Feature: cobol-parser, Property 5: Sequence-area and past-column-72 insensitivity
    @Property(tries = 150)
    void sequenceAreaAndPastColumn72Insensitivity(@ForAll("programs") Program ast, @ForAll("seeds") long seed) {
        String text = new CobolPrinter().print(ast);
        String noisy = TextArbitraries.noiseOutsideCodeArea(text, new Random(seed));
        assertThat(AstEquality.equal(new FrontEnd().parse(noisy), ast)).as("with noise:%n%s", noisy).isTrue();
    }

    // Feature: cobol-parser, Property 7: Case insensitivity
    @Property(tries = 150)
    void caseInsensitivity(@ForAll("programs") Program ast, @ForAll("seeds") long seed) {
        String text = new CobolPrinter().print(ast);
        String recased = TextArbitraries.recase(text, new Random(seed));
        assertThat(AstEquality.equal(new FrontEnd().parse(recased), ast)).as("re-cased:%n%s", recased).isTrue();
    }
}
