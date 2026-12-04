package dev.seance.core.parser;

import java.util.List;

import dev.seance.core.ast.DataItem;
import dev.seance.core.ast.Program;
import dev.seance.core.lexer.Token;
import dev.seance.core.lexer.TokenType;

/**
 * Recursive-descent parser for the Supported_Subset (Reqs 8-16). Produces an unvalidated
 * {@link Program}; semantic checks are the Validator's job.
 *
 * <p>A Parser instance parses one token list; {@link #currentToken()} reports where it stopped, which
 * the FrontEnd exception boundary uses to position unexpected internal errors.
 */
public final class Parser {

    private TokenCursor cursor;

    public Program parse(List<Token> tokens) {
        cursor = new TokenCursor(tokens);
        TokenCursor c = cursor;

        Token first = c.peek();
        identificationDivision(c);
        if (c.atWord("ENVIRONMENT")) {
            environmentDivision(c);
        }
        List<DataItem> workingStorage = List.of();
        if (c.atWord("DATA")) {
            workingStorage = dataDivision(c);
        }
        ProcedureParser.Body body = procedureDivision(c);
        if (!c.atEof()) {
            throw c.expected("end of source");
        }
        String programId = this.programId;
        return new Program(programId, workingStorage, body.leading(), body.paragraphs(), first.line());
    }

    /** The token the parser was looking at, or null before parsing started. */
    public Token currentToken() {
        return cursor == null ? null : cursor.current();
    }

    private String programId;

    // ------------------------------------------------------------------ IDENTIFICATION

    private void identificationDivision(TokenCursor c) {
        c.expectWord("IDENTIFICATION", "IDENTIFICATION DIVISION");
        c.expectWord("DIVISION", "DIVISION after IDENTIFICATION");
        c.expectPeriod("after IDENTIFICATION DIVISION");
        c.expectWord("PROGRAM-ID", "the PROGRAM-ID paragraph");
        if (c.atPeriod()) {
            c.advance();
        }
        Token name = c.peek();
        if (name.type() != TokenType.WORD || Keywords.isReserved(name.text())) {
            throw c.expected("the program name after PROGRAM-ID");
        }
        c.advance();
        programId = name.text();
        c.expectPeriod("after the program name");

        while (c.peek().type() == TokenType.WORD && Keywords.IGNORABLE_ID_PARAGRAPHS.contains(c.peek().text())) {
            Token header = c.advance();
            c.expectPeriod("after " + header.text());
            // Comment entry: skip everything up to the next header.
            while (!c.atEof() && !atIdentificationParagraph(c) && !atDivisionHeader(c)) {
                c.advance();
            }
        }
    }

    private static boolean atIdentificationParagraph(TokenCursor c) {
        Token t = c.peek();
        return t.type() == TokenType.WORD && Keywords.IGNORABLE_ID_PARAGRAPHS.contains(t.text())
                && c.peek(1).type() == TokenType.PERIOD;
    }

    private static boolean atDivisionHeader(TokenCursor c) {
        Token t = c.peek();
        return (t.isWord("ENVIRONMENT") || t.isWord("DATA") || t.isWord("PROCEDURE") || t.isWord("IDENTIFICATION"))
                && c.peek(1).isWord("DIVISION");
    }

    // ------------------------------------------------------------------ ENVIRONMENT

    private static void environmentDivision(TokenCursor c) {
        c.advance(); // ENVIRONMENT
        c.expectWord("DIVISION", "DIVISION after ENVIRONMENT");
        c.expectPeriod("after ENVIRONMENT DIVISION");
        if (c.atWord("CONFIGURATION")) {
            c.advance();
            c.expectWord("SECTION", "SECTION after CONFIGURATION");
            c.expectPeriod("after CONFIGURATION SECTION");
            while (!c.atEof() && !atDivisionHeader(c) && !atInputOutput(c)) {
                c.advance();
            }
        }
        if (atInputOutput(c)) {
            throw TokenCursor.unsupported(c.peek(), "INPUT-OUTPUT SECTION (file I/O)");
        }
        if (!atDivisionHeader(c)) {
            throw c.expected("CONFIGURATION SECTION, DATA DIVISION or PROCEDURE DIVISION");
        }
    }

    private static boolean atInputOutput(TokenCursor c) {
        return c.atWord("INPUT-OUTPUT") && c.peek(1).isWord("SECTION");
    }

    // ------------------------------------------------------------------ DATA

    private static List<DataItem> dataDivision(TokenCursor c) {
        c.advance(); // DATA
        c.expectWord("DIVISION", "DIVISION after DATA");
        c.expectPeriod("after DATA DIVISION");
        List<DataItem> items = List.of();
        boolean seenWorkingStorage = false;
        while (c.peek().type() == TokenType.WORD && c.peek(1).isWord("SECTION")) {
            Token section = c.peek();
            if (!section.isWord("WORKING-STORAGE")) {
                throw TokenCursor.unsupported(section, section.text() + " SECTION");
            }
            if (seenWorkingStorage) {
                throw new dev.seance.core.ParseException("Duplicate WORKING-STORAGE SECTION",
                        section.line(), section.column());
            }
            seenWorkingStorage = true;
            c.advance();
            c.advance(); // SECTION
            c.expectPeriod("after WORKING-STORAGE SECTION");
            items = new DataDivisionParser(c).entries();
        }
        return items;
    }

    // ------------------------------------------------------------------ PROCEDURE

    private static ProcedureParser.Body procedureDivision(TokenCursor c) {
        c.expectWord("PROCEDURE", "PROCEDURE DIVISION");
        c.expectWord("DIVISION", "DIVISION after PROCEDURE");
        if (c.atWord("USING")) {
            throw TokenCursor.unsupported(c.peek(), "PROCEDURE DIVISION USING");
        }
        if (c.atWord("RETURNING")) {
            throw TokenCursor.unsupported(c.peek(), "PROCEDURE DIVISION RETURNING");
        }
        c.expectPeriod("after PROCEDURE DIVISION");
        return new ProcedureParser(c).body();
    }
}
