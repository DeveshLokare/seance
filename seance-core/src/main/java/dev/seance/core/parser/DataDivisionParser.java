package dev.seance.core.parser;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;

import dev.seance.core.ParseException;
import dev.seance.core.UnsupportedFeatureException;
import dev.seance.core.ast.DataItem;
import dev.seance.core.ast.Figurative;
import dev.seance.core.ast.FigurativeValue;
import dev.seance.core.ast.NumericValue;
import dev.seance.core.ast.StringValue;
import dev.seance.core.ast.TypedPic;
import dev.seance.core.ast.Value;
import dev.seance.core.lexer.Token;
import dev.seance.core.lexer.TokenType;

/** WORKING-STORAGE data description entries (Req 9). */
final class DataDivisionParser {

    private final TokenCursor c;
    private final PicParser picParser = new PicParser();

    DataDivisionParser(TokenCursor cursor) {
        this.c = cursor;
    }

    /** Mutable entry used while nesting is resolved. */
    private static final class Entry {
        final int level;
        final Token levelToken;
        final Token nameToken;
        final Optional<TypedPic> pic;
        final Optional<Value> value;
        final Token valueToken; // null when no VALUE
        final List<Entry> children = new ArrayList<>();

        Entry(int level, Token levelToken, Token nameToken, Optional<TypedPic> pic, Optional<Value> value,
              Token valueToken) {
            this.level = level;
            this.levelToken = levelToken;
            this.nameToken = nameToken;
            this.pic = pic;
            this.value = value;
            this.valueToken = valueToken;
        }

        DataItem build() {
            return new DataItem(level, nameToken.text(), pic, value,
                    children.stream().map(Entry::build).toList(),
                    nameToken.line(), nameToken.column(),
                    valueToken == null ? 0 : valueToken.line(), valueToken == null ? 0 : valueToken.column());
        }
    }

    /** Parses entries while the current token is a level number. */
    List<DataItem> entries() {
        List<Entry> top = new ArrayList<>();
        Deque<Entry> open = new ArrayDeque<>();
        while (c.peek().type() == TokenType.NUMERIC_LITERAL) {
            // Resolve nesting as soon as the level number is known, so that an error in an earlier
            // entry (for example a missing PIC) is reported before anything in this entry.
            Token levelToken = c.advance();
            int level = level(levelToken);
            if (level == 1 || level == 77) {
                closeAll(open);
                Entry e = entryBody(level, levelToken);
                top.add(e);
                open.push(e);
                continue;
            }
            // A level-77 item is never closed by level comparison, so a following 05-49 entry is
            // reported as "level 77 as a group" below.
            while (!open.isEmpty() && open.peek().level != 77 && open.peek().level >= level) {
                close(open.pop());
            }
            Entry parent = open.peek();
            if (parent == null) {
                throw new ParseException("Level " + levelToken.text()
                        + " item must be subordinate to a level-01 group item", levelToken.line(), levelToken.column());
            }
            if (parent.level == 77) {
                throw new UnsupportedFeatureException("Level 77 item " + parent.nameToken.text()
                        + " cannot have subordinate items (level 77 as a group is not supported)",
                        levelToken.line(), levelToken.column());
            }
            if (parent.pic.isPresent()) {
                throw new ParseException("Data item " + parent.nameToken.text()
                        + " has a PIC clause, so it cannot have subordinate items", levelToken.line(),
                        levelToken.column());
            }
            if (parent.valueToken != null) {
                throw new UnsupportedFeatureException("VALUE on a group item (" + parent.nameToken.text()
                        + ") is not supported", parent.valueToken.line(), parent.valueToken.column());
            }
            Entry e = entryBody(level, levelToken);
            parent.children.add(e);
            open.push(e);
        }
        closeAll(open);
        return top.stream().map(Entry::build).toList();
    }

    private static void closeAll(Deque<Entry> open) {
        while (!open.isEmpty()) {
            close(open.pop());
        }
    }

    /** An item without PIC must have children (Req 9.9). */
    private static void close(Entry e) {
        if (e.pic.isEmpty() && e.children.isEmpty()) {
            String what = e.level == 77 ? "Level 77 item " : "Elementary item ";
            throw new ParseException(what + e.nameToken.text() + " has no PIC clause",
                    e.levelToken.line(), e.levelToken.column());
        }
    }

    private Entry entryBody(int level, Token levelToken) {
        Token nameToken = c.peek();
        if (nameToken.isWord("FILLER")) {
            throw TokenCursor.unsupported(nameToken, "FILLER");
        }
        if (nameToken.type() != TokenType.WORD || Keywords.isReserved(nameToken.text())) {
            throw c.expected("a data name after level " + levelToken.text());
        }
        c.advance();

        Optional<TypedPic> pic = Optional.empty();
        Optional<Value> value = Optional.empty();
        Token valueToken = null;
        boolean usageSeen = false;

        while (!c.atPeriod()) {
            Token t = c.peek();
            if (t.type() != TokenType.WORD) {
                throw c.expected("'.' to end the data description entry for " + nameToken.text());
            }
            switch (t.text()) {
                case "PIC", "PICTURE" -> {
                    if (pic.isPresent()) {
                        throw new ParseException("Duplicate PIC clause for " + nameToken.text(), t.line(), t.column());
                    }
                    c.advance();
                    c.acceptWord("IS");
                    Token picToken = c.peek();
                    if (picToken.type() != TokenType.WORD) {
                        throw c.expected("a PIC character string");
                    }
                    c.advance();
                    pic = Optional.of(picParser.parse(picToken.text(), picToken.line(), picToken.column()));
                }
                case "VALUE" -> {
                    if (valueToken != null) {
                        throw new ParseException("Duplicate VALUE clause for " + nameToken.text(), t.line(), t.column());
                    }
                    valueToken = c.advance();
                    c.acceptWord("IS");
                    value = Optional.of(valueLiteral());
                }
                case "USAGE" -> {
                    c.advance();
                    c.acceptWord("IS");
                    usage(usageSeen, nameToken);
                    usageSeen = true;
                }
                case "DISPLAY" -> {
                    usage(usageSeen, nameToken);
                    usageSeen = true;
                }
                case "OCCURS" -> throw TokenCursor.unsupported(t, "OCCURS (tables)");
                case "REDEFINES" -> throw TokenCursor.unsupported(t, "REDEFINES");
                default -> {
                    if (Keywords.UNSUPPORTED_USAGES.contains(t.text())) {
                        throw TokenCursor.unsupported(t, "USAGE " + t.text());
                    }
                    if (Keywords.UNSUPPORTED_DATA_CLAUSES.contains(t.text())) {
                        throw TokenCursor.unsupported(t, "The " + t.text() + " clause");
                    }
                    if (t.text().equals("VALUES")) {
                        throw TokenCursor.unsupported(t, "VALUES (multiple values)");
                    }
                    throw c.expected("'.' to end the data description entry for " + nameToken.text());
                }
            }
        }
        c.advance(); // period
        return new Entry(level, levelToken, nameToken, pic, value, valueToken);
    }

    private void usage(boolean usageSeen, Token nameToken) {
        Token t = c.peek();
        if (t.isWord("DISPLAY")) {
            if (usageSeen) {
                throw new ParseException("Duplicate USAGE clause for " + nameToken.text(), t.line(), t.column());
            }
            c.advance();
            return;
        }
        if (t.type() == TokenType.WORD && Keywords.UNSUPPORTED_USAGES.contains(t.text())) {
            throw TokenCursor.unsupported(t, "USAGE " + t.text());
        }
        throw c.expected("DISPLAY after USAGE");
    }

    private Value valueLiteral() {
        Token t = c.peek();
        switch (t.type()) {
            case NUMERIC_LITERAL -> {
                c.advance();
                return new NumericValue(new BigDecimal(t.text()));
            }
            case ALPHANUMERIC_LITERAL -> {
                c.advance();
                return new StringValue(t.text());
            }
            case WORD -> {
                if (Keywords.FIGURATIVE_ZERO.contains(t.text())) {
                    c.advance();
                    return new FigurativeValue(Figurative.ZERO);
                }
                if (Keywords.FIGURATIVE_SPACE.contains(t.text())) {
                    c.advance();
                    return new FigurativeValue(Figurative.SPACE);
                }
                if (Keywords.UNSUPPORTED_FIGURATIVES.contains(t.text())) {
                    throw TokenCursor.unsupported(t, "The figurative constant " + t.text());
                }
                throw c.expected("a literal, ZERO or SPACES after VALUE");
            }
            default -> throw c.expected("a literal, ZERO or SPACES after VALUE");
        }
    }

    private static int level(Token t) {
        String s = t.text();
        if (!s.chars().allMatch(ch -> ch >= '0' && ch <= '9') || s.length() > 2) {
            throw new ParseException("Invalid level number " + s, t.line(), t.column());
        }
        int level = Integer.parseInt(s);
        if (level == 1 || level == 77 || level >= 5 && level <= 49) {
            return level;
        }
        if (level == 66) {
            throw TokenCursor.unsupported(t, "Level 66 (RENAMES)");
        }
        if (level == 88) {
            throw TokenCursor.unsupported(t, "Level 88 (condition names)");
        }
        if (level >= 2 && level <= 4) {
            throw TokenCursor.unsupported(t, "Level number " + s + " (use 01, 05-49 or 77)");
        }
        throw new ParseException("Invalid level number " + s, t.line(), t.column());
    }
}
