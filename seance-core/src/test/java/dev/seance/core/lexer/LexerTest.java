package dev.seance.core.lexer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.seance.core.ParseException;
import dev.seance.core.SeanceException;
import dev.seance.core.UnsupportedFeatureException;
import dev.seance.core.source.NormalizedLine;

class LexerTest {

    private final Lexer lexer = new Lexer();

    private List<Token> lex(String... codeLines) {
        List<NormalizedLine> lines = new java.util.ArrayList<>();
        for (int i = 0; i < codeLines.length; i++) {
            lines.add(new NormalizedLine(codeLines[i], i + 1));
        }
        return lexer.tokenize(lines);
    }

    private static List<TokenType> types(List<Token> tokens) {
        return tokens.stream().map(Token::type).toList();
    }

    private static List<String> texts(List<Token> tokens) {
        return tokens.stream().map(Token::text).toList();
    }

    @Test
    void producesEveryTokenTypeEndingInOneEof() {
        List<Token> tokens = lex("MOVE 12 TO X. DISPLAY 'Hi' ( ) =");
        assertThat(types(tokens)).containsExactly(
                TokenType.WORD, TokenType.NUMERIC_LITERAL, TokenType.WORD, TokenType.WORD, TokenType.PERIOD,
                TokenType.WORD, TokenType.ALPHANUMERIC_LITERAL, TokenType.OPERATOR, TokenType.OPERATOR,
                TokenType.OPERATOR, TokenType.EOF);
        assertThat(tokens).filteredOn(t -> t.type() == TokenType.EOF).hasSize(1);
    }

    @Test
    void emptyInputYieldsEofAtLineOneColumnOne() {
        List<Token> tokens = lexer.tokenize(List.of());
        assertThat(tokens).containsExactly(new Token(TokenType.EOF, "", 1, 1, ""));
    }

    @Test
    void eofIsPositionedJustAfterTheLastToken() {
        List<Token> tokens = lexer.tokenize(List.of(new NormalizedLine("  STOP RUN", 4)));
        Token eof = tokens.get(tokens.size() - 1);
        assertThat(eof.line()).isEqualTo(4);
        assertThat(eof.column()).isEqualTo(8 + 10);
    }

    @Test
    void tokensCarryOriginalLineAndColumnAcrossLines() {
        List<Token> tokens = lexer.tokenize(List.of(
                new NormalizedLine("MOVE A", 3),
                new NormalizedLine("    TO B.", 5)));
        assertThat(tokens.get(0)).isEqualTo(new Token(TokenType.WORD, "MOVE", 3, 8));
        assertThat(tokens.get(1)).isEqualTo(new Token(TokenType.WORD, "A", 3, 13));
        assertThat(tokens.get(2)).isEqualTo(new Token(TokenType.WORD, "TO", 5, 12));
        assertThat(tokens.get(3)).isEqualTo(new Token(TokenType.WORD, "B", 5, 15));
        assertThat(tokens.get(4)).isEqualTo(new Token(TokenType.PERIOD, ".", 5, 16));
    }

    @Test
    void wordsAreUpperCasedAndKeepRawText() {
        Token t = lex("ws-Total").get(0);
        assertThat(t.text()).isEqualTo("WS-TOTAL");
        assertThat(t.raw()).isEqualTo("ws-Total");
    }

    @Test
    void wordsMayStartWithDigitsAndContainHyphens() {
        assertThat(texts(lex("100-MAIN A--B X1"))).containsExactly("100-MAIN", "A--B", "X1", "");
        assertThat(types(lex("100-MAIN"))).containsExactly(TokenType.WORD, TokenType.EOF);
    }

    @Test
    void wordEndingWithHyphenIsRejected() {
        assertThatThrownBy(() -> lex("  ABC- X"))
                .isExactlyInstanceOf(ParseException.class)
                .satisfies(e -> assertThat(((SeanceException) e).column()).isEqualTo(10));
    }

    @Test
    void decimalLiteralVersusSentencePeriod() {
        List<Token> tokens = lex("MOVE 3.14 TO X.");
        assertThat(tokens.get(1)).isEqualTo(new Token(TokenType.NUMERIC_LITERAL, "3.14", 1, 13));
        assertThat(tokens.get(4).type()).isEqualTo(TokenType.PERIOD);

        List<Token> endOfSentence = lex("ADD 3. MOVE 1");
        assertThat(types(endOfSentence)).containsExactly(TokenType.WORD, TokenType.NUMERIC_LITERAL,
                TokenType.PERIOD, TokenType.WORD, TokenType.NUMERIC_LITERAL, TokenType.EOF);
        assertThat(endOfSentence.get(1).text()).isEqualTo("3");
    }

    @Test
    void signedLiterals() {
        assertThat(texts(lex("-5 +12.50 - 3"))).containsExactly("-5", "+12.50", "-", "3", "");
        assertThat(types(lex("-5"))).containsExactly(TokenType.NUMERIC_LITERAL, TokenType.EOF);
    }

    @Test
    void alphanumericLiteralsPreserveCaseAndUndoubleDelimiters() {
        List<Token> tokens = lex("'It''s ok' \"say \"\"hi\"\"\" 'a\"b' \"\"");
        assertThat(texts(tokens)).containsExactly("It's ok", "say \"hi\"", "a\"b", "", "");
        assertThat(tokens.get(0).raw()).isEqualTo("'It''s ok'");
        assertThat(tokens.get(1).column()).isEqualTo(8 + 11);
    }

    @ParameterizedTest
    @ValueSource(strings = {"+", "-", "*", "/", "**", "(", ")", "=", ">", "<", ">=", "<="})
    void recognizesEachOperator(String op) {
        List<Token> tokens = lex("A " + op + " B");
        assertThat(tokens.get(1)).isEqualTo(new Token(TokenType.OPERATOR, op, 1, 10));
    }

    @Test
    void maximalMunchForMultiCharacterOperators() {
        assertThat(texts(lex("A**B>=C<=D"))).containsExactly("A", "**", "B", ">=", "C", "<=", "D", "");
        assertThat(texts(lex("(A)*(B)"))).containsExactly("(", "A", ")", "*", "(", "B", ")", "");
    }

    @Test
    void unterminatedLiteralReportsOpeningDelimiter() {
        assertThatThrownBy(() -> lex("DISPLAY 'oops"))
                .isExactlyInstanceOf(ParseException.class)
                .hasMessageContaining("Unterminated")
                .satisfies(e -> {
                    assertThat(((SeanceException) e).line()).isEqualTo(1);
                    assertThat(((SeanceException) e).column()).isEqualTo(16);
                });
    }

    @Test
    void unknownCharacterIsNamed() {
        assertThatThrownBy(() -> lexer.tokenize(List.of(new NormalizedLine("A", 1), new NormalizedLine("  B @ C", 2))))
                .isExactlyInstanceOf(ParseException.class)
                .hasMessageContaining("'@'")
                .satisfies(e -> {
                    assertThat(((SeanceException) e).line()).isEqualTo(2);
                    assertThat(((SeanceException) e).column()).isEqualTo(12);
                });
    }

    @Test
    void periodNotFollowedBySpaceIsRejected() {
        assertThatThrownBy(() -> lex("A.B"))
                .isExactlyInstanceOf(ParseException.class)
                .hasMessageContaining("'.'")
                .satisfies(e -> assertThat(((SeanceException) e).column()).isEqualTo(9));
    }

    @Test
    void eighteenDigitsAreAcceptedNineteenAreUnsupported() {
        assertThat(lex("123456789012345678").get(0).type()).isEqualTo(TokenType.NUMERIC_LITERAL);
        assertThat(lex("1234567890.12345678").get(0).type()).isEqualTo(TokenType.NUMERIC_LITERAL);
        assertThatThrownBy(() -> lex("X 1234567890123456789"))
                .isExactlyInstanceOf(UnsupportedFeatureException.class)
                .satisfies(e -> assertThat(((SeanceException) e).column()).isEqualTo(10));
        assertThatThrownBy(() -> lex("-12345678901.12345678"))
                .isExactlyInstanceOf(UnsupportedFeatureException.class)
                .satisfies(e -> assertThat(((SeanceException) e).column()).isEqualTo(8));
    }

    @Test
    void picStringIsOneWordToken() {
        List<Token> tokens = lex("05 A PIC S9(5)V99 VALUE 0.", "05 B PICTURE IS x(10).", "05 C PIC $,$$9.99.");
        assertThat(texts(tokens)).containsExactly(
                "05", "A", "PIC", "S9(5)V99", "VALUE", "0", ".",
                "05", "B", "PICTURE", "IS", "X(10)", ".",
                "05", "C", "PIC", "$,$$9.99", ".", "");
        assertThat(tokens.get(3)).isEqualTo(new Token(TokenType.WORD, "S9(5)V99", 1, 17));
        assertThat(tokens.get(11).raw()).isEqualTo("x(10)");
    }

    @Test
    void picStringMayFollowOnTheNextLine() {
        assertThat(texts(lex("05 A PIC", "   9(3)."))).containsExactly("05", "A", "PIC", "9(3)", ".", "");
    }
}
