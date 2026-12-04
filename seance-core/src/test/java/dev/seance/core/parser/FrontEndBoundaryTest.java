package dev.seance.core.parser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import org.junit.jupiter.api.Test;

import dev.seance.core.ParseException;
import dev.seance.core.UnsupportedFeatureException;
import dev.seance.core.lexer.Token;
import dev.seance.core.lexer.TokenType;

/** Task 11.7: the FrontEnd exception boundary. */
class FrontEndBoundaryTest {

    @Test
    void internalFailureBecomesParseExceptionAtTheCurrentTokenWithCause() {
        NullPointerException bug = new NullPointerException("simulated parser bug");
        Throwable t = catchThrowable(() -> FrontEnd.guarded(() -> {
            throw bug;
        }, () -> new Token(TokenType.WORD, "MOVE", 7, 12)));
        assertThat(t).isExactlyInstanceOf(ParseException.class).hasCause(bug);
        ParseException e = (ParseException) t;
        assertThat(e.line()).isEqualTo(7);
        assertThat(e.column()).isEqualTo(12);
    }

    @Test
    void errorsAreConvertedToo() {
        StackOverflowError overflow = new StackOverflowError();
        Throwable t = catchThrowable(() -> FrontEnd.guarded(() -> {
            throw overflow;
        }, () -> null));
        assertThat(t).isExactlyInstanceOf(ParseException.class).hasCause(overflow);
        assertThat(((ParseException) t).line()).isEqualTo(1);
        assertThat(((ParseException) t).column()).isEqualTo(1);
    }

    @Test
    void seanceExceptionsPassThroughUnchanged() {
        UnsupportedFeatureException original = new UnsupportedFeatureException("x", 3, 4);
        Throwable t = catchThrowable(() -> FrontEnd.guarded(() -> {
            throw original;
        }, () -> null));
        assertThat(t).isSameAs(original);
    }

    @Test
    void unguardedEntryPointParsesTheSameWay() {
        String src = ParserTestSupport.proc("STOP RUN.");
        assertThat(new FrontEnd().parseUnguarded(src).leadingStatements()).hasSize(1);
        Throwable t = catchThrowable(() -> new FrontEnd().parseUnguarded(ParserTestSupport.proc("FOO X.")));
        assertThat(t).isExactlyInstanceOf(ParseException.class).hasNoCause();
    }
}
