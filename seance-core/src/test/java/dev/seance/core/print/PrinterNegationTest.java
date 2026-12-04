package dev.seance.core.print;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.ast.AstEquality;
import dev.seance.core.ast.Continue;
import dev.seance.core.ast.DataItem;
import dev.seance.core.ast.Identifier;
import dev.seance.core.ast.If;
import dev.seance.core.ast.Not;
import dev.seance.core.ast.NumericPic;
import dev.seance.core.ast.Paragraph;
import dev.seance.core.ast.Program;
import dev.seance.core.ast.RelOp;
import dev.seance.core.ast.Relational;
import dev.seance.core.ast.Sign;
import dev.seance.core.ast.SignCondition;
import dev.seance.core.ast.Condition;
import dev.seance.core.parser.FrontEnd;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The printer must write a NOT over a negated condition with parentheses, which GnuCOBOL requires. */
class PrinterNegationTest {

    private static Program programWith(Condition condition) {
        DataItem a = new DataItem(77, "A", Optional.of(new NumericPic(3, 0, true)), Optional.empty(), List.of());
        DataItem b = new DataItem(77, "B", Optional.of(new NumericPic(3, 0, true)), Optional.empty(), List.of());
        If statement = new If(condition, List.of(new Continue(0, 0, "")), List.of(), 0, 0, "");
        return new Program("T", List.of(a, b), List.of(statement), List.<Paragraph>of(), 0);
    }

    private static void assertPrintsAndRoundTrips(Condition condition, String expectedText) {
        Program program = programWith(condition);
        String text = new CobolPrinter().print(program);
        assertThat(text).contains(expectedText);
        Program back = new FrontEnd().parse(text);
        assertThat(AstEquality.equal(back, program)).as(text).isTrue();
    }

    private static Identifier id(String name) {
        return new Identifier(name);
    }

    @Test
    void notOverNotEqualGetsParentheses() {
        assertPrintsAndRoundTrips(new Not(new Relational(id("A"), RelOp.NE, id("B"))), "NOT (A NOT = B)");
    }

    @Test
    void notOverANegatedSignConditionGetsParentheses() {
        assertPrintsAndRoundTrips(new Not(new SignCondition(id("A"), Sign.NEGATIVE, true)),
                "NOT (A IS NOT NEGATIVE)");
    }

    @Test
    void otherNotsKeepTheirShortForm() {
        assertPrintsAndRoundTrips(new Not(new Relational(id("A"), RelOp.LE, id("B"))), "NOT A <= B");
        assertPrintsAndRoundTrips(new Not(new SignCondition(id("A"), Sign.NEGATIVE, false)), "NOT A IS NEGATIVE");
        assertPrintsAndRoundTrips(new Relational(id("A"), RelOp.NE, id("B")), "IF A NOT = B");
    }
}