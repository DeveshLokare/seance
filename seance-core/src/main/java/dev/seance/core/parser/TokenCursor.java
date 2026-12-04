package dev.seance.core.parser;

import java.util.List;

import dev.seance.core.ParseException;
import dev.seance.core.UnsupportedFeatureException;
import dev.seance.core.lexer.Token;
import dev.seance.core.lexer.TokenType;

/** Position in the token stream plus the error helpers shared by the parser parts. */
final class TokenCursor {

    private final List<Token> tokens;
    private int pos;

    TokenCursor(List<Token> tokens) {
        if (tokens.isEmpty() || tokens.get(tokens.size() - 1).type() != TokenType.EOF) {
            throw new IllegalArgumentException("token list must end with EOF");
        }
        this.tokens = tokens;
    }

    /** The current token. A COPY word is rejected as soon as the parser reaches it (Req 16.3). */
    Token peek() {
        Token t = tokens.get(pos);
        if (t.isWord("COPY")) {
            throw new UnsupportedFeatureException("COPY is not supported (copybooks are out of scope)",
                    t.line(), t.column());
        }
        return t;
    }

    /** Lookahead without the COPY check; {@code k = 0} is the current token. */
    Token peek(int k) {
        return tokens.get(Math.min(pos + k, tokens.size() - 1));
    }

    Token advance() {
        Token t = peek();
        if (t.type() != TokenType.EOF) {
            pos++;
        }
        return t;
    }

    int position() {
        return pos;
    }

    /** Position of the current token, for the exception boundary. */
    Token current() {
        return tokens.get(pos);
    }

    boolean atEof() {
        return peek().type() == TokenType.EOF;
    }

    boolean atWord(String word) {
        return peek().isWord(word);
    }

    boolean atOperator(String op) {
        return peek().isOperator(op);
    }

    boolean atPeriod() {
        return peek().type() == TokenType.PERIOD;
    }

    boolean acceptWord(String word) {
        if (atWord(word)) {
            advance();
            return true;
        }
        return false;
    }

    Token expectWord(String word, String expected) {
        if (!atWord(word)) {
            throw expected(expected);
        }
        return advance();
    }

    Token expectPeriod(String context) {
        if (!atPeriod()) {
            throw expected("'.' " + context);
        }
        return advance();
    }

    /** A ParseException at the current token naming what was expected and what was found. */
    ParseException expected(String expected) {
        Token t = peek();
        return expectedAt(t, expected);
    }

    static ParseException expectedAt(Token t, String expected) {
        if (t.type() == TokenType.EOF) {
            return new ParseException("Expected " + expected + " but reached the end of the source",
                    t.line(), t.column());
        }
        return new ParseException("Expected " + expected + " but found " + t.describe(), t.line(), t.column());
    }

    static UnsupportedFeatureException unsupported(Token t, String what) {
        return new UnsupportedFeatureException(what + " is not supported", t.line(), t.column());
    }

    /** Statement_Text: raw text of tokens [from, to) joined by single spaces. */
    String text(int from, int to) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < to && i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.type() == TokenType.EOF) {
                break;
            }
            if (!sb.isEmpty()) {
                sb.append(' ');
            }
            sb.append(t.raw());
        }
        return sb.toString();
    }
}
