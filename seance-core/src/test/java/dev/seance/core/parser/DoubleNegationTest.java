package dev.seance.core.parser;

import static dev.seance.core.parser.ParserTestSupport.error;
import static dev.seance.core.parser.ParserTestSupport.proc;
import static dev.seance.core.parser.ParserTestSupport.single;
import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.ParseException;
import dev.seance.core.ast.If;
import dev.seance.core.ast.Not;
import org.junit.jupiter.api.Test;

/**
 * Regression tests for a bug found by the equivalence checker's differential property (Property 2): GnuCOBOL
 * 3.2.0 rejects a NOT in front of a condition that has its own NOT ("invalid expression: boolean expected with
 * logical operator"), for example {@code NOT A NOT = B} and {@code NOT A IS NOT NEGATIVE}. With parentheses
 * ({@code NOT (A NOT = B)}) and with a single NOT it compiles. Séance accepted the first group.
 */
class DoubleNegationTest {

    @Test
    void aNotInFrontOfAConditionWithItsOwnNotIsRejectedAtTheFirstNot() {
        error(proc("IF NOT 1 NOT = 2 CONTINUE."), ParseException.class, 4, 11);
        error(proc("IF NOT 1 NOT > 2 CONTINUE."), ParseException.class, 4, 11);
        error(proc("IF NOT 1 IS NOT = 2 CONTINUE."), ParseException.class, 4, 11);
        error(proc("IF NOT 1 IS NOT GREATER THAN 2 CONTINUE."), ParseException.class, 4, 11);
        error(proc("IF NOT 1 IS NOT NEGATIVE CONTINUE."), ParseException.class, 4, 11);
    }

    @Test
    void theSameAfterAndAndOrIsRejected() {
        error(proc("IF 1 = 1 AND NOT 2 NOT = 3 CONTINUE."), ParseException.class, 4, 21);
        error(proc("IF 1 = 1 OR NOT 2 IS NOT POSITIVE CONTINUE."), ParseException.class, 4, 20);
    }

    @Test
    void messageTellsToUseParentheses() {
        assertThat(error(proc("IF NOT 1 NOT = 2 CONTINUE.")).getMessage()).contains("NOT").contains("parenthes");
    }

    @Test
    void parenthesesOrASingleNotAreAccepted() {
        for (String condition : new String[] {"NOT (1 NOT = 2)", "NOT (1 IS NOT NEGATIVE)", "NOT 1 = 2", "NOT 1 <= 2",
            "NOT 1 IS NEGATIVE", "1 NOT = 2", "1 IS NOT NEGATIVE", "NOT (1 = 1 AND 2 NOT = 3)",
            "1 = 1 AND NOT 2 = 3"}) {
            If statement = (If) single("IF " + condition + " CONTINUE.");
            assertThat(statement.thenBranch()).as(condition).hasSize(1);
        }
    }

    @Test
    void aParenthesizedNegatedConditionStillBuildsANotOfTheRelation() {
        If statement = (If) single("IF NOT (1 NOT = 2) CONTINUE.");
        assertThat(statement.condition()).isInstanceOf(Not.class);
    }
}