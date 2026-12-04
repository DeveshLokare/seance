package dev.seance.core.lexer;

import java.util.Objects;

/**
 * A lexical unit.
 *
 * @param type   token class
 * @param text   normalized text: upper case for words, unescaped content (no delimiters) for
 *               alphanumeric literals, the literal characters otherwise
 * @param line   Original_Line_Number
 * @param column Original_Column of the first character
 * @param raw    the exact source characters of the token (used for Statement_Text and end positions)
 */
public record Token(TokenType type, String text, int line, int column, String raw) {

    public Token {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(raw, "raw");
    }

    public Token(TokenType type, String text, int line, int column) {
        this(type, text, line, column, text);
    }

    /** Column just after the last source character of this token. */
    public int endColumn() {
        return column + raw.length();
    }

    public boolean isWord(String word) {
        return type == TokenType.WORD && text.equals(word);
    }

    public boolean isOperator(String op) {
        return type == TokenType.OPERATOR && text.equals(op);
    }

    /** Human-readable description for error messages. */
    public String describe() {
        return switch (type) {
            case EOF -> "end of source";
            case PERIOD -> "'.'";
            case ALPHANUMERIC_LITERAL -> "literal " + raw;
            default -> "'" + text + "'";
        };
    }
}
