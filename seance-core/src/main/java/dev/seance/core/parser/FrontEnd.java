package dev.seance.core.parser;

import java.util.List;
import java.util.function.Supplier;

import dev.seance.core.ParseException;
import dev.seance.core.SeanceException;
import dev.seance.core.ast.Program;
import dev.seance.core.lexer.Lexer;
import dev.seance.core.lexer.Token;
import dev.seance.core.source.NormalizedLine;
import dev.seance.core.source.SourceNormalizer;

/**
 * Single entry point: SourceNormalizer, then Lexer, then Parser. Returns an unvalidated Program.
 *
 * <p>{@link #parse} is an exception boundary (Req 20.2): any exception that is not a
 * {@link SeanceException} is an internal bug and is rethrown as a {@link ParseException} at the
 * parser's current token (else line 1, column 1) with the original throwable as its cause.
 */
public final class FrontEnd {

    private final SourceNormalizer normalizer = new SourceNormalizer();
    private final Lexer lexer = new Lexer();

    public Program parse(String source) {
        Parser parser = new Parser();
        return guarded(() -> run(source, parser), parser::currentToken);
    }

    /** The pipeline without the exception boundary; used by robustness tests to detect internal bugs. */
    Program parseUnguarded(String source) {
        return run(source, new Parser());
    }

    /**
     * Runs the stages so that the reported error is the first one in source order (Req 19.6): a
     * normalizer or lexer error is held back while the tokens before it are parsed, and a parser error
     * wins if it lies earlier. A parser error at the artificial end of a truncated token stream does not
     * count, because it is only a consequence of the held-back error.
     */
    private Program run(String source, Parser parser) {
        SourceNormalizer.Result normalized = normalizer.normalizePartial(source);
        Lexer.Result lexed = lexer.tokenizePartial(normalized.lines());
        SeanceException pending = lexed.error() != null ? lexed.error() : normalized.error();
        if (pending == null) {
            return parser.parse(lexed.tokens());
        }
        try {
            parser.parse(lexed.tokens());
        } catch (SeanceException parseError) {
            Token at = parser.currentToken();
            boolean atArtificialEnd = at != null && at.type() == dev.seance.core.lexer.TokenType.EOF;
            if (!atArtificialEnd && before(parseError, pending)) {
                throw parseError;
            }
        }
        throw pending;
    }

    private static boolean before(SeanceException a, SeanceException b) {
        return a.line() < b.line() || a.line() == b.line() && a.column() < b.column();
    }

    static <T> T guarded(Supplier<T> body, Supplier<Token> position) {
        try {
            return body.get();
        } catch (SeanceException e) {
            throw e;
        } catch (RuntimeException | Error e) {
            Token at = safePosition(position);
            int line = at == null ? 1 : Math.max(1, at.line());
            int column = at == null ? 1 : Math.max(1, at.column());
            throw new ParseException("Internal error while parsing (" + e.getClass().getSimpleName()
                    + "); please report this source", line, column, e);
        }
    }

    private static Token safePosition(Supplier<Token> position) {
        try {
            return position.get();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
