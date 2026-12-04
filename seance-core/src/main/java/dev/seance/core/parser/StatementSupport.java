package dev.seance.core.parser;

import dev.seance.core.ast.Identifier;
import dev.seance.core.lexer.Token;
import dev.seance.core.lexer.TokenType;

/** Small token-level helpers shared by the statement and expression parsers. */
final class StatementSupport {

    private StatementSupport() {
    }

    /** Whether the current token can be a data name or paragraph name. */
    static boolean atIdentifier(TokenCursor c) {
        Token t = c.peek();
        return t.type() == TokenType.WORD && !Keywords.isReserved(t.text());
    }

    /**
     * Consumes a data name. Qualification ({@code OF}/{@code IN}) and subscripts or reference
     * modification ({@code A(1)}, {@code A(1:2)}) are rejected as unsupported.
     */
    static Identifier identifier(TokenCursor c) {
        if (!atIdentifier(c)) {
            throw c.expected("an identifier");
        }
        Token name = c.advance();
        Token next = c.peek();
        if (next.isWord("OF") || next.isWord("IN")) {
            throw TokenCursor.unsupported(next, "Qualified data names (" + next.text() + ")");
        }
        if (next.isOperator("(") && next.line() == name.line() && next.column() == name.endColumn()) {
            throw TokenCursor.unsupported(next, "Subscripts and reference modification on " + name.text());
        }
        return new Identifier(name.text(), name.line(), name.column());
    }
}
