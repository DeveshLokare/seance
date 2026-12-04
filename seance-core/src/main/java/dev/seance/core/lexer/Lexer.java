package dev.seance.core.lexer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import dev.seance.core.ParseException;
import dev.seance.core.SeanceException;
import dev.seance.core.UnsupportedFeatureException;
import dev.seance.core.source.NormalizedLine;

/**
 * Converts Normalized_Lines into positioned tokens (Req 5). Keywords are not recognized here; the
 * parser decides what a WORD means.
 *
 * <p>One context rule: the character string after {@code PIC} / {@code PICTURE} (and an optional
 * {@code IS}) is delivered as a single WORD token holding the whole PIC string, so that symbols such
 * as {@code 9(3)V99} or edited symbols ({@code $ , .}) reach the PicParser intact. A trailing period
 * followed by whitespace or end of line is still a separate PERIOD token.
 */
public final class Lexer {

    public static final int MAX_NUMERIC_DIGITS = 18;

    /** Tokens before the first error (always ending with EOF), and that error (null when there is none). */
    public record Result(List<Token> tokens, SeanceException error) {
    }

    public List<Token> tokenize(List<NormalizedLine> lines) {
        Result r = tokenizePartial(lines);
        if (r.error() != null) {
            throw r.error();
        }
        return r.tokens();
    }

    /**
     * Tokenizes up to the first error and returns it instead of throwing. The token list still ends with
     * an EOF token, placed after the last good token.
     */
    public Result tokenizePartial(List<NormalizedLine> lines) {
        return new Run(lines).run();
    }

    private static final class Run {
        private final List<NormalizedLine> lines;
        private final List<Token> tokens = new ArrayList<>();
        /** 0 = normal, 1 = after PIC/PICTURE (IS allowed), 2 = after PIC IS. */
        private int picState;

        Run(List<NormalizedLine> lines) {
            this.lines = lines;
        }

        Result run() {
            SeanceException error = null;
            try {
                for (NormalizedLine line : lines) {
                    lexLine(line);
                }
            } catch (SeanceException e) {
                error = e;
            }
            if (tokens.isEmpty()) {
                tokens.add(new Token(TokenType.EOF, "", 1, 1, ""));
            } else {
                Token last = tokens.get(tokens.size() - 1);
                tokens.add(new Token(TokenType.EOF, "", last.line(), last.endColumn(), ""));
            }
            return new Result(List.copyOf(tokens), error);
        }

        private void lexLine(NormalizedLine nl) {
            String s = nl.code();
            int n = s.length();
            int lineNo = nl.originalLineNumber();
            int i = 0;
            while (i < n) {
                char c = s.charAt(i);
                if (c == ' ') {
                    i++;
                    continue;
                }
                if (picState != 0) {
                    i = lexPicContext(s, i, nl);
                    continue;
                }
                if (isLetter(c) || isDigit(c)) {
                    i = lexWordOrNumber(s, i, nl);
                } else if ((c == '+' || c == '-') && i + 1 < n && isDigit(s.charAt(i + 1))) {
                    i = lexNumber(s, i, i + 1, nl);
                } else if (c == '\'' || c == '"') {
                    i = lexString(s, i, nl);
                } else if (c == '*') {
                    if (i + 1 < n && s.charAt(i + 1) == '*') {
                        add(TokenType.OPERATOR, "**", lineNo, nl.columnOf(i), "**");
                        i += 2;
                    } else {
                        add(TokenType.OPERATOR, "*", lineNo, nl.columnOf(i), "*");
                        i++;
                    }
                } else if (c == '>' || c == '<') {
                    if (i + 1 < n && s.charAt(i + 1) == '=') {
                        String op = c + "=";
                        add(TokenType.OPERATOR, op, lineNo, nl.columnOf(i), op);
                        i += 2;
                    } else {
                        add(TokenType.OPERATOR, String.valueOf(c), lineNo, nl.columnOf(i), String.valueOf(c));
                        i++;
                    }
                } else if (c == '+' || c == '-' || c == '/' || c == '=' || c == '(' || c == ')') {
                    add(TokenType.OPERATOR, String.valueOf(c), lineNo, nl.columnOf(i), String.valueOf(c));
                    i++;
                } else if (c == '.' && (i + 1 == n || s.charAt(i + 1) == ' ')) {
                    add(TokenType.PERIOD, ".", lineNo, nl.columnOf(i), ".");
                    i++;
                } else {
                    throw new ParseException("Unexpected character '" + printable(c) + "'",
                            lineNo, nl.columnOf(i));
                }
            }
        }

        /** Handles the optional IS and the PIC character string after PIC/PICTURE. */
        private int lexPicContext(String s, int i, NormalizedLine nl) {
            int n = s.length();
            int end = i;
            while (end < n && s.charAt(end) != ' ') {
                end++;
            }
            String chunk = s.substring(i, end);
            // A period ending the chunk (followed by whitespace or end of line) is a separator.
            boolean trailingPeriod = chunk.endsWith(".");
            String body = trailingPeriod ? chunk.substring(0, chunk.length() - 1) : chunk;

            if (picState == 1 && body.equalsIgnoreCase("IS")) {
                add(TokenType.WORD, "IS", nl.originalLineNumber(), nl.columnOf(i), body);
                picState = 2;
            } else {
                if (!body.isEmpty()) {
                    add(TokenType.WORD, body.toUpperCase(Locale.ROOT), nl.originalLineNumber(), nl.columnOf(i), body);
                }
                picState = 0;
            }
            if (trailingPeriod) {
                add(TokenType.PERIOD, ".", nl.originalLineNumber(), nl.columnOf(end - 1), ".");
                picState = 0;
            }
            return end;
        }

        private int lexWordOrNumber(String s, int start, NormalizedLine nl) {
            int n = s.length();
            int end = start;
            boolean hasLetter = false;
            while (end < n && (isLetter(s.charAt(end)) || isDigit(s.charAt(end)) || s.charAt(end) == '-')) {
                hasLetter |= isLetter(s.charAt(end));
                end++;
            }
            if (!hasLetter) {
                return lexNumber(s, start, start, nl);
            }
            String raw = s.substring(start, end);
            if (raw.endsWith("-")) {
                throw new ParseException("Invalid word '" + raw + "': a word must not end with a hyphen",
                        nl.originalLineNumber(), nl.columnOf(start));
            }
            String word = raw.toUpperCase(Locale.ROOT);
            add(TokenType.WORD, word, nl.originalLineNumber(), nl.columnOf(start), raw);
            if (word.equals("PIC") || word.equals("PICTURE")) {
                picState = 1;
            }
            return end;
        }

        /** {@code start} is the first character (maybe a sign); {@code digitsStart} the first digit. */
        private int lexNumber(String s, int start, int digitsStart, NormalizedLine nl) {
            int n = s.length();
            int i = digitsStart;
            while (i < n && isDigit(s.charAt(i))) {
                i++;
            }
            int digits = i - digitsStart;
            if (i + 1 < n && s.charAt(i) == '.' && isDigit(s.charAt(i + 1))) {
                i++;
                int fracStart = i;
                while (i < n && isDigit(s.charAt(i))) {
                    i++;
                }
                digits += i - fracStart;
            }
            String raw = s.substring(start, i);
            if (digits > MAX_NUMERIC_DIGITS) {
                throw new UnsupportedFeatureException(
                        "Numeric literal " + raw + " has " + digits + " digits; at most "
                                + MAX_NUMERIC_DIGITS + " digits are supported",
                        nl.originalLineNumber(), nl.columnOf(start));
            }
            add(TokenType.NUMERIC_LITERAL, raw, nl.originalLineNumber(), nl.columnOf(start), raw);
            return i;
        }

        private int lexString(String s, int start, NormalizedLine nl) {
            char delim = s.charAt(start);
            int n = s.length();
            StringBuilder content = new StringBuilder();
            int i = start + 1;
            while (true) {
                if (i >= n) {
                    throw new ParseException("Unterminated alphanumeric literal; missing closing " + delim,
                            nl.originalLineNumber(), nl.columnOf(start));
                }
                char c = s.charAt(i);
                if (c == delim) {
                    if (i + 1 < n && s.charAt(i + 1) == delim) {
                        content.append(delim);
                        i += 2;
                        continue;
                    }
                    i++;
                    break;
                }
                content.append(c);
                i++;
            }
            add(TokenType.ALPHANUMERIC_LITERAL, content.toString(), nl.originalLineNumber(), nl.columnOf(start),
                    s.substring(start, i));
            return i;
        }

        private void add(TokenType type, String text, int line, int column, String raw) {
            tokens.add(new Token(type, text, line, column, raw));
        }
    }

    private static boolean isLetter(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static String printable(char c) {
        if (c < 0x20 || c == 0x7f) {
            return String.format("\\u%04x", (int) c);
        }
        return String.valueOf(c);
    }
}
