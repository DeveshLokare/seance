package dev.seance.core.parser;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import dev.seance.core.ParseException;
import dev.seance.core.UnsupportedFeatureException;
import dev.seance.core.ast.Accept;
import dev.seance.core.ast.AddGiving;
import dev.seance.core.ast.AddTo;
import dev.seance.core.ast.Compute;
import dev.seance.core.ast.Condition;
import dev.seance.core.ast.Continue;
import dev.seance.core.ast.Display;
import dev.seance.core.ast.DisplayOperand;
import dev.seance.core.ast.DivideByGiving;
import dev.seance.core.ast.DivideInto;
import dev.seance.core.ast.DivideIntoGiving;
import dev.seance.core.ast.Expression;
import dev.seance.core.ast.Figurative;
import dev.seance.core.ast.FigurativeOperand;
import dev.seance.core.ast.Goback;
import dev.seance.core.ast.Identifier;
import dev.seance.core.ast.If;
import dev.seance.core.ast.Move;
import dev.seance.core.ast.MultiplyBy;
import dev.seance.core.ast.MultiplyGiving;
import dev.seance.core.ast.Operand;
import dev.seance.core.ast.Paragraph;
import dev.seance.core.ast.Perform;
import dev.seance.core.ast.PerformKind;
import dev.seance.core.ast.PerformOnce;
import dev.seance.core.ast.PerformTimes;
import dev.seance.core.ast.PerformUntil;
import dev.seance.core.ast.PerformVarying;
import dev.seance.core.ast.RoundTarget;
import dev.seance.core.ast.Statement;
import dev.seance.core.ast.StopRun;
import dev.seance.core.ast.StringLiteral;
import dev.seance.core.ast.SubtractFrom;
import dev.seance.core.ast.SubtractGiving;
import dev.seance.core.lexer.Token;
import dev.seance.core.lexer.TokenType;

/**
 * PROCEDURE DIVISION body: sentences, paragraphs and every supported statement (Reqs 10, 11, 13-16).
 *
 * <p>Scope handling follows the open-block rules of the design: a sentence period closes every open
 * IF; END-IF closes the innermost IF; an inline PERFORM is closed only by END-PERFORM, so a period
 * inside one is an error. The open blocks are the Java call stack of {@link #parseIf} and
 * {@link #parsePerform}; the counters below give precise error messages.
 */
final class ProcedureParser {

    static final int MAX_BLOCK_DEPTH = 100;

    private final TokenCursor c;
    private final ExpressionParser expr;
    private int openIfs;
    private int openInlinePerforms;
    private int blockDepth;

    ProcedureParser(TokenCursor cursor) {
        this.c = cursor;
        this.expr = new ExpressionParser(cursor);
    }

    record Body(List<Statement> leading, List<Paragraph> paragraphs) {
    }

    Body body() {
        List<Statement> leading = new ArrayList<>();
        List<Paragraph> paragraphs = new ArrayList<>();
        Token paraName = null;
        List<Statement> current = leading;

        while (!c.atEof()) {
            Token t = c.peek();
            if (t.type() == TokenType.WORD && !Keywords.isReserved(t.text())) {
                if (c.peek(1).isWord("SECTION")) {
                    throw new UnsupportedFeatureException("SECTIONs in the PROCEDURE DIVISION are not supported ("
                            + t.text() + " SECTION); use paragraphs only", t.line(), t.column());
                }
                if (c.peek(1).type() == TokenType.PERIOD) {
                    if (paraName != null) {
                        paragraphs.add(new Paragraph(paraName.text(), current, paraName.line(), paraName.column()));
                    }
                    paraName = c.advance();
                    c.advance(); // period
                    current = new ArrayList<>();
                    continue;
                }
            }
            if (c.atPeriod()) {
                c.advance(); // empty sentence
                continue;
            }
            current.addAll(sentence());
        }
        if (paraName != null) {
            paragraphs.add(new Paragraph(paraName.text(), current, paraName.line(), paraName.column()));
        }
        return new Body(leading, paragraphs);
    }

    private List<Statement> sentence() {
        List<Statement> statements = statementList();
        Token t = c.peek();
        if (t.type() == TokenType.PERIOD) {
            c.advance();
            return statements;
        }
        if (t.isWord("ELSE")) {
            throw new ParseException("ELSE without a matching IF (or the IF already has an ELSE)",
                    t.line(), t.column());
        }
        if (t.isWord("END-IF")) {
            throw new ParseException("END-IF without a matching IF", t.line(), t.column());
        }
        if (t.isWord("END-PERFORM")) {
            throw new ParseException("END-PERFORM without a matching inline PERFORM", t.line(), t.column());
        }
        throw c.expected("'.' to end the sentence");
    }

    /** Statements up to (not including) a period, ELSE, END-IF, END-PERFORM or end of source. */
    private List<Statement> statementList() {
        List<Statement> out = new ArrayList<>();
        while (true) {
            Token t = c.peek();
            if (t.type() == TokenType.PERIOD || t.type() == TokenType.EOF
                    || t.isWord("ELSE") || t.isWord("END-IF") || t.isWord("END-PERFORM")) {
                return out;
            }
            out.add(statement());
        }
    }

    private Statement statement() {
        Token t = c.peek();
        if (t.type() != TokenType.WORD) {
            throw c.expected("a statement");
        }
        int start = c.position();
        return switch (t.text()) {
            case "MOVE" -> parseMove(start);
            case "ADD" -> parseAdd(start);
            case "SUBTRACT" -> parseSubtract(start);
            case "MULTIPLY" -> parseMultiply(start);
            case "DIVIDE" -> parseDivide(start);
            case "COMPUTE" -> parseCompute(start);
            case "IF" -> parseIf(start);
            case "PERFORM" -> parsePerform(start);
            case "DISPLAY" -> parseDisplay(start);
            case "ACCEPT" -> parseAccept(start);
            case "STOP" -> {
                c.advance();
                if (!c.atWord("RUN")) {
                    throw c.expected("RUN after STOP");
                }
                c.advance();
                yield new StopRun(t.line(), t.column(), text(start));
            }
            case "GOBACK" -> {
                c.advance();
                yield new Goback(t.line(), t.column(), text(start));
            }
            case "CONTINUE" -> {
                c.advance();
                yield new Continue(t.line(), t.column(), text(start));
            }
            case "GO" -> throw TokenCursor.unsupported(t, "GO TO");
            case "NEXT" -> {
                if (c.peek(1).isWord("SENTENCE")) {
                    throw TokenCursor.unsupported(t, "NEXT SENTENCE");
                }
                throw unknownVerb(t);
            }
            default -> {
                if (Keywords.UNSUPPORTED_VERBS.contains(t.text())) {
                    throw TokenCursor.unsupported(t, "The " + t.text() + " statement");
                }
                throw unknownVerb(t);
            }
        };
    }

    private static ParseException unknownVerb(Token t) {
        return new ParseException("Unknown statement '" + t.text() + "'; expected a COBOL verb such as MOVE, ADD,"
                + " COMPUTE, IF, PERFORM or DISPLAY", t.line(), t.column());
    }

    private String text(int start) {
        return c.text(start, c.position());
    }

    // ------------------------------------------------------------------ MOVE and arithmetic

    private Statement parseMove(int start) {
        Token verb = c.advance();
        if (c.atWord("CORRESPONDING") || c.atWord("CORR")) {
            throw TokenCursor.unsupported(c.peek(), "MOVE CORRESPONDING");
        }
        DisplayOperand source = valueOperand("a value to MOVE");
        c.expectWord("TO", "TO in MOVE");
        List<Identifier> targets = new ArrayList<>();
        targets.add(StatementSupport.identifier(c));
        while (StatementSupport.atIdentifier(c)) {
            targets.add(StatementSupport.identifier(c));
        }
        return new Move(source, targets, verb.line(), verb.column(), text(start));
    }

    private Statement parseAdd(int start) {
        Token verb = c.advance();
        rejectCorresponding();
        List<Operand> addends = operands("ADD");
        if (c.atWord("TO")) {
            c.advance();
            List<RoundTarget> targets = new ArrayList<>();
            targets.add(roundTarget());
            while (StatementSupport.atIdentifier(c)) {
                targets.add(roundTarget());
            }
            if (c.atWord("GIVING")) {
                throw TokenCursor.unsupported(c.peek(), "ADD ... TO ... GIVING");
            }
            rejectSizeError();
            return new AddTo(addends, targets, verb.line(), verb.column(), text(start));
        }
        if (c.atWord("GIVING")) {
            c.advance();
            RoundTarget giving = roundTarget();
            rejectExtraReceivers("ADD ... GIVING");
            rejectSizeError();
            return new AddGiving(addends, giving, verb.line(), verb.column(), text(start));
        }
        throw c.expected("TO or GIVING in ADD");
    }

    private Statement parseSubtract(int start) {
        Token verb = c.advance();
        rejectCorresponding();
        List<Operand> subtrahends = operands("SUBTRACT");
        c.expectWord("FROM", "FROM in SUBTRACT");
        Token minuendToken = c.peek();
        Operand minuend = operand("the value to SUBTRACT FROM");
        if (c.atWord("GIVING")) {
            c.advance();
            RoundTarget giving = roundTarget();
            rejectExtraReceivers("SUBTRACT ... GIVING");
            rejectSizeError();
            return new SubtractGiving(subtrahends, minuend, giving, verb.line(), verb.column(), text(start));
        }
        RoundTarget target = receiving(minuend, minuendToken);
        rejectExtraReceivers("SUBTRACT ... FROM with several receiving fields");
        rejectSizeError();
        return new SubtractFrom(subtrahends, target, verb.line(), verb.column(), text(start));
    }

    private Statement parseMultiply(int start) {
        Token verb = c.advance();
        Operand a = operand("the multiplier");
        c.expectWord("BY", "BY in MULTIPLY");
        Token bToken = c.peek();
        Operand b = operand("the value to MULTIPLY BY");
        if (c.atWord("GIVING")) {
            c.advance();
            RoundTarget giving = roundTarget();
            rejectExtraReceivers("MULTIPLY ... GIVING");
            rejectSizeError();
            return new MultiplyGiving(a, b, giving, verb.line(), verb.column(), text(start));
        }
        RoundTarget target = receiving(b, bToken);
        rejectExtraReceivers("MULTIPLY ... BY with several receiving fields");
        rejectSizeError();
        return new MultiplyBy(a, target, verb.line(), verb.column(), text(start));
    }

    private Statement parseDivide(int start) {
        Token verb = c.advance();
        Operand first = operand("the first DIVIDE operand");
        if (c.atWord("INTO")) {
            c.advance();
            Token secondToken = c.peek();
            Operand second = operand("the value to DIVIDE INTO");
            if (c.atWord("GIVING")) {
                c.advance();
                RoundTarget giving = roundTarget();
                rejectRemainder();
                rejectExtraReceivers("DIVIDE ... GIVING");
                rejectSizeError();
                return new DivideIntoGiving(first, second, giving, verb.line(), verb.column(), text(start));
            }
            RoundTarget target = receiving(second, secondToken);
            rejectRemainder();
            rejectExtraReceivers("DIVIDE ... INTO with several receiving fields");
            rejectSizeError();
            return new DivideInto(first, target, verb.line(), verb.column(), text(start));
        }
        if (c.atWord("BY")) {
            c.advance();
            Operand divisor = operand("the divisor");
            c.expectWord("GIVING", "GIVING in DIVIDE ... BY");
            RoundTarget giving = roundTarget();
            rejectRemainder();
            rejectExtraReceivers("DIVIDE ... GIVING");
            rejectSizeError();
            return new DivideByGiving(first, divisor, giving, verb.line(), verb.column(), text(start));
        }
        throw c.expected("INTO or BY in DIVIDE");
    }

    private Statement parseCompute(int start) {
        Token verb = c.advance();
        Identifier target = StatementSupport.identifier(c);
        boolean rounded = c.acceptWord("ROUNDED");
        if (StatementSupport.atIdentifier(c)) {
            throw TokenCursor.unsupported(c.peek(), "COMPUTE with several receiving fields");
        }
        if (c.atWord("EQUAL")) {
            throw TokenCursor.unsupported(c.peek(), "COMPUTE ... EQUAL (use =)");
        }
        if (!c.atOperator("=")) {
            throw c.expected("'=' in COMPUTE");
        }
        c.advance();
        Expression e = expr.expression();
        rejectSizeError();
        return new Compute(target, rounded, e, verb.line(), verb.column(), text(start));
    }

    /** A sending operand list: at least one identifier or numeric literal. */
    private List<Operand> operands(String verb) {
        List<Operand> out = new ArrayList<>();
        out.add(operand("an identifier or numeric literal after " + verb));
        while (StatementSupport.atIdentifier(c) || c.peek().type() == TokenType.NUMERIC_LITERAL) {
            out.add(operand("an identifier or numeric literal"));
        }
        return out;
    }

    private Operand operand(String expected) {
        Token t = c.peek();
        if (t.type() == TokenType.NUMERIC_LITERAL) {
            c.advance();
            return ExpressionParser.numberLiteral(t);
        }
        if (StatementSupport.atIdentifier(c)) {
            return StatementSupport.identifier(c);
        }
        rejectUnsupportedOperandWord(t);
        throw c.expected(expected);
    }

    /** MOVE source / DISPLAY operand: identifier, numeric or alphanumeric literal, ZERO or SPACE. */
    private DisplayOperand valueOperand(String expected) {
        Token t = c.peek();
        switch (t.type()) {
            case NUMERIC_LITERAL -> {
                c.advance();
                return ExpressionParser.numberLiteral(t);
            }
            case ALPHANUMERIC_LITERAL -> {
                c.advance();
                return new StringLiteral(t.text(), t.line(), t.column());
            }
            case WORD -> {
                if (Keywords.FIGURATIVE_ZERO.contains(t.text())) {
                    c.advance();
                    return new FigurativeOperand(Figurative.ZERO, t.line(), t.column());
                }
                if (Keywords.FIGURATIVE_SPACE.contains(t.text())) {
                    c.advance();
                    return new FigurativeOperand(Figurative.SPACE, t.line(), t.column());
                }
                if (StatementSupport.atIdentifier(c)) {
                    return StatementSupport.identifier(c);
                }
                rejectUnsupportedOperandWord(t);
                throw c.expected(expected);
            }
            default -> throw c.expected(expected);
        }
    }

    private static void rejectUnsupportedOperandWord(Token t) {
        if (t.isWord("FUNCTION")) {
            throw TokenCursor.unsupported(t, "FUNCTION (intrinsic functions)");
        }
        if (t.type() == TokenType.WORD && Keywords.UNSUPPORTED_FIGURATIVES.contains(t.text())) {
            throw TokenCursor.unsupported(t, "The figurative constant " + t.text());
        }
    }

    private boolean isValueOperandStart() {
        Token t = c.peek();
        return switch (t.type()) {
            case NUMERIC_LITERAL, ALPHANUMERIC_LITERAL -> true;
            case WORD -> Keywords.FIGURATIVE_ZERO.contains(t.text()) || Keywords.FIGURATIVE_SPACE.contains(t.text())
                    || Keywords.UNSUPPORTED_FIGURATIVES.contains(t.text()) || t.isWord("FUNCTION")
                    || StatementSupport.atIdentifier(c);
            default -> false;
        };
    }

    private RoundTarget roundTarget() {
        Identifier id = StatementSupport.identifier(c);
        boolean rounded = c.acceptWord("ROUNDED");
        return new RoundTarget(id.name(), rounded, id.line(), id.column());
    }

    /** Turns the already parsed operand into the receiving field; a literal cannot receive a result. */
    private RoundTarget receiving(Operand parsed, Token at) {
        if (!(parsed instanceof Identifier id)) {
            throw TokenCursor.expectedAt(at, "an identifier to receive the result");
        }
        boolean rounded = c.acceptWord("ROUNDED");
        if (c.atWord("GIVING")) {
            Token g = c.peek();
            throw new ParseException("ROUNDED belongs after the GIVING field, not before GIVING", g.line(), g.column());
        }
        return new RoundTarget(id.name(), rounded, id.line(), id.column());
    }

    private void rejectExtraReceivers(String what) {
        if (StatementSupport.atIdentifier(c)) {
            throw TokenCursor.unsupported(c.peek(), what);
        }
    }

    private void rejectCorresponding() {
        if (c.atWord("CORRESPONDING") || c.atWord("CORR")) {
            throw TokenCursor.unsupported(c.peek(), "CORRESPONDING");
        }
    }

    private void rejectRemainder() {
        if (c.atWord("REMAINDER")) {
            throw TokenCursor.unsupported(c.peek(), "DIVIDE ... REMAINDER");
        }
    }

    private void rejectSizeError() {
        Token t = c.peek();
        if (t.isWord("ON") && c.peek(1).isWord("SIZE") || t.isWord("SIZE")) {
            throw TokenCursor.unsupported(t, "ON SIZE ERROR");
        }
        if (t.isWord("NOT") && (c.peek(1).isWord("ON") || c.peek(1).isWord("SIZE"))) {
            throw TokenCursor.unsupported(t, "NOT ON SIZE ERROR");
        }
    }

    // ------------------------------------------------------------------ IF

    private Statement parseIf(int start) {
        Token verb = c.advance();
        enterBlock(verb);
        openIfs++;
        try {
            Condition cond = expr.condition();
            c.acceptWord("THEN");
            String header = text(start);
            List<Statement> thenBranch = statementList();
            List<Statement> elseBranch = List.of();
            if (c.atWord("ELSE")) {
                Token elseToken = c.advance();
                elseBranch = statementList();
                if (elseBranch.isEmpty()) {
                    throw new ParseException("ELSE must be followed by a statement; GnuCOBOL rejects an empty ELSE",
                            elseToken.line(), elseToken.column());
                }
            } else if (thenBranch.isEmpty()) {
                // GnuCOBOL accepts an empty THEN only in front of an ELSE that has statements.
                throw new ParseException("IF must be followed by a statement; GnuCOBOL rejects an IF without one",
                        verb.line(), verb.column());
            }
            Token end = c.peek();
            if (end.isWord("END-IF")) {
                c.advance();
            } else if (end.isWord("END-PERFORM") && openInlinePerforms > 0) {
                throw new ParseException("END-PERFORM while the IF at line " + verb.line()
                        + " is still open; close the IF with END-IF first", end.line(), end.column());
            }
            // A period, ELSE (belonging to an outer IF), END-PERFORM or end of source closes it implicitly.
            return new If(cond, thenBranch, elseBranch, verb.line(), verb.column(), header);
        } finally {
            openIfs--;
            blockDepth--;
        }
    }

    // ------------------------------------------------------------------ PERFORM

    private Statement parsePerform(int start) {
        Token verb = c.advance();
        Token t = c.peek();
        boolean inline;
        if (t.type() == TokenType.NUMERIC_LITERAL) {
            inline = true;
        } else if (t.isWord("UNTIL") || t.isWord("VARYING") || t.isWord("WITH") || t.isWord("TEST")) {
            inline = true;
        } else if (StatementSupport.atIdentifier(c)) {
            inline = c.peek(1).isWord("TIMES");
        } else if (t.type() == TokenType.WORD && Keywords.isVerb(t.text())) {
            throw TokenCursor.unsupported(t, "Inline PERFORM without TIMES, UNTIL or VARYING");
        } else {
            throw c.expected("a paragraph name, TIMES, UNTIL or VARYING after PERFORM");
        }

        if (!inline) {
            Identifier para = StatementSupport.identifier(c);
            if (c.atWord("THRU") || c.atWord("THROUGH")) {
                throw TokenCursor.unsupported(c.peek(), "PERFORM ... " + c.peek().text());
            }
            PerformKind kind = performKind(true);
            return new Perform(Optional.of(para), kind, List.of(), verb.line(), verb.column(), text(start));
        }

        PerformKind kind = performKind(false);
        String header = text(start);
        enterBlock(verb);
        openInlinePerforms++;
        try {
            List<Statement> body = statementList();
            Token end = c.peek();
            if (end.isWord("END-PERFORM")) {
                c.advance();
                return new Perform(Optional.empty(), kind, body, verb.line(), verb.column(), header);
            }
            if (end.type() == TokenType.PERIOD) {
                throw new ParseException("Period inside the inline PERFORM at line " + verb.line()
                        + "; an inline PERFORM must end with END-PERFORM", end.line(), end.column());
            }
            throw c.expected("END-PERFORM to close the inline PERFORM at line " + verb.line());
        } finally {
            openInlinePerforms--;
            blockDepth--;
        }
    }

    /** The phrase after the paragraph name (out-of-line) or after PERFORM (inline). */
    private PerformKind performKind(boolean outOfLine) {
        Token t = c.peek();
        boolean countStart = t.type() == TokenType.NUMERIC_LITERAL || StatementSupport.atIdentifier(c);
        if (countStart && c.peek(1).isWord("TIMES")) {
            Operand count = timesCount();
            c.advance(); // TIMES
            return new PerformTimes(count);
        }
        if (t.type() == TokenType.NUMERIC_LITERAL) {
            c.advance();
            throw c.expected("TIMES after the PERFORM count");
        }
        testBefore();
        if (c.atWord("UNTIL")) {
            c.advance();
            return new PerformUntil(expr.condition());
        }
        if (c.atWord("VARYING")) {
            c.advance();
            Identifier control = StatementSupport.identifier(c);
            c.expectWord("FROM", "FROM in PERFORM VARYING");
            Operand from = operand("the FROM value of PERFORM VARYING");
            c.expectWord("BY", "BY in PERFORM VARYING");
            Operand by = operand("the BY value of PERFORM VARYING");
            if (c.atWord("WITH") || c.atWord("TEST")) {
                throw c.expected("UNTIL in PERFORM VARYING (WITH TEST BEFORE goes before VARYING)");
            }
            c.expectWord("UNTIL", "UNTIL in PERFORM VARYING");
            Condition until = expr.condition();
            if (c.atWord("AFTER")) {
                throw TokenCursor.unsupported(c.peek(), "PERFORM VARYING ... AFTER");
            }
            return new PerformVarying(control, from, by, until);
        }
        if (outOfLine) {
            return new PerformOnce();
        }
        throw c.expected("TIMES, UNTIL or VARYING in the inline PERFORM");
    }

    /** Accepts {@code WITH TEST BEFORE} / {@code TEST BEFORE}; rejects TEST AFTER. */
    private void testBefore() {
        Token first = c.peek();
        if (!first.isWord("WITH") && !first.isWord("TEST")) {
            return;
        }
        if (first.isWord("WITH")) {
            c.advance();
        }
        c.expectWord("TEST", "TEST after WITH");
        if (c.atWord("AFTER")) {
            throw TokenCursor.unsupported(first, "PERFORM WITH TEST AFTER");
        }
        c.expectWord("BEFORE", "BEFORE or AFTER after TEST");
        if (!c.atWord("UNTIL") && !c.atWord("VARYING")) {
            throw c.expected("UNTIL or VARYING after WITH TEST BEFORE");
        }
    }

    private Operand timesCount() {
        Token t = c.peek();
        if (t.type() == TokenType.NUMERIC_LITERAL) {
            if (!t.text().chars().allMatch(ch -> ch >= '0' && ch <= '9')) {
                throw new ParseException("The PERFORM TIMES count " + t.text() + " must be an unsigned integer",
                        t.line(), t.column());
            }
            c.advance();
            return ExpressionParser.numberLiteral(t);
        }
        return StatementSupport.identifier(c);
    }

    // ------------------------------------------------------------------ DISPLAY, ACCEPT

    private Statement parseDisplay(int start) {
        Token verb = c.advance();
        List<DisplayOperand> operands = new ArrayList<>();
        operands.add(valueOperand("a value to DISPLAY"));
        while (isValueOperandStart()) {
            operands.add(valueOperand("a value to DISPLAY"));
        }
        rejectUpon();
        boolean noAdvancing = false;
        if (c.atWord("WITH") || c.atWord("NO")) {
            c.acceptWord("WITH");
            c.expectWord("NO", "NO ADVANCING after WITH");
            c.expectWord("ADVANCING", "ADVANCING after NO");
            noAdvancing = true;
        }
        rejectUpon();
        return new Display(operands, noAdvancing, verb.line(), verb.column(), text(start));
    }

    private void rejectUpon() {
        if (c.atWord("UPON")) {
            throw TokenCursor.unsupported(c.peek(), "DISPLAY UPON");
        }
    }

    private Statement parseAccept(int start) {
        Token verb = c.advance();
        Identifier target = StatementSupport.identifier(c);
        if (c.atWord("FROM")) {
            throw TokenCursor.unsupported(c.peek(), "ACCEPT FROM");
        }
        return new Accept(target, verb.line(), verb.column(), text(start));
    }

    // ------------------------------------------------------------------ nesting guard

    private void enterBlock(Token at) {
        if (blockDepth >= MAX_BLOCK_DEPTH) {
            throw new ParseException("IF and PERFORM statements are nested more than " + MAX_BLOCK_DEPTH
                    + " levels deep", at.line(), at.column());
        }
        blockDepth++;
    }
}
