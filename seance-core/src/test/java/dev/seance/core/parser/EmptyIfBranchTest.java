package dev.seance.core.parser;

import static dev.seance.core.parser.ParserTestSupport.error;
import static dev.seance.core.parser.ParserTestSupport.proc;
import static dev.seance.core.parser.ParserTestSupport.single;
import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.ParseException;
import dev.seance.core.ast.If;
import org.junit.jupiter.api.Test;

/**
 * Regression tests for a bug found by the equivalence checker's differential property (Property 2): GnuCOBOL
 * 3.2.0 rejects an IF with no statement (compile error "syntax error, unexpected END-IF" or "IF without
 * imperative statement") and an ELSE with no statement, but Séance accepted them. Probed with {@code cobc -x}:
 * an empty THEN is accepted only when a non-empty ELSE follows (a warning with -Wdialect).
 */
class EmptyIfBranchTest {

    @Test
    void anIfWithNoStatementAtAllIsRejected() {
        error(proc("IF 1 = 1", "END-IF."), ParseException.class, 4, 8);
        error(proc("IF 1 = 1."), ParseException.class, 4, 8);
        error(proc("IF 1 = 1 THEN", "END-IF."), ParseException.class, 4, 8);
    }

    @Test
    void anElseWithNoStatementIsRejectedAtTheElse() {
        error(proc("IF 1 = 1", "CONTINUE", "ELSE", "END-IF."), ParseException.class, 6, 8);
        error(proc("IF 1 = 1", "ELSE", "END-IF."), ParseException.class, 5, 8);
        error(proc("IF 1 = 1 CONTINUE ELSE."), ParseException.class, 4, 26);
    }

    @Test
    void anEmptyInnerIfIsRejectedToo() {
        error(proc("IF 1 = 1", "IF 2 = 2", "END-IF", "END-IF."), ParseException.class, 5, 8);
    }

    @Test
    void messagesSayWhatIsMissing() {
        assertThat(error(proc("IF 1 = 1", "END-IF.")).getMessage()).contains("IF").contains("statement");
        assertThat(error(proc("IF 1 = 1 CONTINUE ELSE.")).getMessage()).contains("ELSE").contains("statement");
    }

    @Test
    void anEmptyThenBeforeANonEmptyElseIsAccepted() {
        If withEnd = (If) single("IF 1 = 1", "ELSE", "CONTINUE", "END-IF.");
        assertThat(withEnd.thenBranch()).isEmpty();
        assertThat(withEnd.elseBranch()).hasSize(1);
        If withPeriod = (If) single("IF 1 = 1 ELSE CONTINUE.");
        assertThat(withPeriod.thenBranch()).isEmpty();
        assertThat(withPeriod.elseBranch()).hasSize(1);
    }

    @Test
    void ordinaryIfsStillParse() {
        If plain = (If) single("IF 1 = 1 CONTINUE.");
        assertThat(plain.thenBranch()).hasSize(1);
        assertThat(plain.elseBranch()).isEmpty();
        If both = (If) single("IF 1 = 1", "CONTINUE", "ELSE", "CONTINUE", "END-IF.");
        assertThat(both.thenBranch()).hasSize(1);
        assertThat(both.elseBranch()).hasSize(1);
    }
}
