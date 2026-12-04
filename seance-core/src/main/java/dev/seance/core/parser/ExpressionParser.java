package dev.seance.core.parser;

import java.math.BigDecimal;

import dev.seance.core.ParseException;
import dev.seance.core.UnsupportedFeatureException;
import dev.seance.core.ast.And;
import dev.seance.core.ast.BinOp;
import dev.seance.core.ast.BinaryOp;
import dev.seance.core.ast.Condition;
import dev.seance.core.ast.Expression;
import dev.seance.core.ast.Figurative;
import dev.seance.core.ast.FigurativeOperand;
import dev.seance.core.ast.Identifier;
import dev.seance.core.ast.Not;
import dev.seance.core.ast.NumberLiteral;
import dev.seance.core.ast.Or;
import dev.seance.core.ast.RelOp;
import dev.seance.core.ast.Relational;
import dev.seance.core.ast.Sign;
import dev.seance.core.ast.SignCondition;
import dev.seance.core.ast.StringLiteral;
import dev.seance.core.ast.UnaryMinus;
import dev.seance.core.lexer.Token;
import dev.seance.core.lexer.TokenType;

/**
 * Arithmetic expressions (Req 12) and conditions (Req 13), one method per precedence level.
 *
 * <p>Nesting is bounded so that hostile input cannot overflow the stack here or in later tree walks:
 * parentheses nest at most {@value #MAX_PAREN_DEPTH} levels (Req 12.7), and the recursion / tree depth of
 * one expression or condition is limited to {@value #MAX_TREE_DEPTH}.
 */
final class ExpressionParser {

    static final int MAX_PAREN_DEPTH = 100;
    static final int MAX_TREE_DEPTH = 250;

    private final TokenCursor c;
    private int parenDepth;
    private int recursion;

    ExpressionParser(TokenCursor cursor) {
        this.c = cursor;
    }

    /** Parsed node plus its tree depth. */
    private record E(Expression node, int depth) {
    }

    private record C(Condition node, int depth) {
    }

    // ------------------------------------------------------------------ expressions

    Expression expression() {
        return addExpr().node;
    }

    private E addExpr() {
        E left = mulExpr();
        while (c.atOperator("+") || c.atOperator("-")) {
            Token op = c.advance();
            E right = mulExpr();
            left = node(new BinaryOp(op.text().equals("+") ? BinOp.ADD : BinOp.SUB, left.node, right.node),
                    Math.max(left.depth, right.depth) + 1, op);
        }
        return left;
    }

    private E mulExpr() {
        E left = unaryExpr();
        while (c.atOperator("*") || c.atOperator("/")) {
            Token op = c.advance();
            E right = unaryExpr();
            left = node(new BinaryOp(op.text().equals("*") ? BinOp.MUL : BinOp.DIV, left.node, right.node),
                    Math.max(left.depth, right.depth) + 1, op);
        }
        return left;
    }

    private E unaryExpr() {
        if (c.atOperator("-")) {
            Token minus = c.advance();
            enter(minus);
            try {
                // GnuCOBOL binds unary minus tighter than ** (probe N18c): - X ** 2 is (- X) ** 2.
                E operand = primary();
                E negated = node(new UnaryMinus(operand.node), operand.depth + 1, minus);
                return powerTail(negated);
            } finally {
                recursion--;
            }
        }
        return powerExpr();
    }

    private E powerExpr() {
        return powerTail(primary());
    }

    private E powerTail(E base) {
        if (c.atOperator("**")) {
            Token op = c.advance();
            enter(op);
            try {
                E exponent = unaryExpr(); // right-associative
                return node(new BinaryOp(BinOp.POW, base.node, exponent.node),
                        Math.max(base.depth, exponent.depth) + 1, op);
            } finally {
                recursion--;
            }
        }
        return base;
    }

    private E primary() {
        Token t = c.peek();
        switch (t.type()) {
            case NUMERIC_LITERAL -> {
                c.advance();
                return new E(numberLiteral(t), 1);
            }
            case ALPHANUMERIC_LITERAL -> {
                c.advance();
                return new E(new StringLiteral(t.text(), t.line(), t.column()), 1);
            }
            case OPERATOR -> {
                if (t.isOperator("(")) {
                    Token open = c.advance();
                    openParen(open);
                    try {
                        E inner = addExpr();
                        expectClose(open);
                        return inner;
                    } finally {
                        closeParen();
                    }
                }
                throw c.expected("an operand (identifier, literal or '(')");
            }
            case WORD -> {
                if (t.isWord("FUNCTION")) {
                    throw TokenCursor.unsupported(t, "FUNCTION (intrinsic functions)");
                }
                if (Keywords.FIGURATIVE_ZERO.contains(t.text())) {
                    c.advance();
                    return new E(new FigurativeOperand(Figurative.ZERO, t.line(), t.column()), 1);
                }
                if (Keywords.FIGURATIVE_SPACE.contains(t.text())) {
                    c.advance();
                    return new E(new FigurativeOperand(Figurative.SPACE, t.line(), t.column()), 1);
                }
                if (Keywords.UNSUPPORTED_FIGURATIVES.contains(t.text())) {
                    throw TokenCursor.unsupported(t, "The figurative constant " + t.text());
                }
                if (Keywords.isReserved(t.text())) {
                    throw c.expected("an operand (identifier, literal or '(')");
                }
                return new E(StatementSupport.identifier(c), 1);
            }
            default -> throw c.expected("an operand (identifier, literal or '(')");
        }
    }

    static NumberLiteral numberLiteral(Token t) {
        return new NumberLiteral(new BigDecimal(t.text()), t.line(), t.column(), t.raw());
    }

    // ------------------------------------------------------------------ conditions

    Condition condition() {
        return orCond().node;
    }

    private C orCond() {
        C left = andCond(false);
        while (c.atWord("OR")) {
            Token op = c.advance();
            C right = andCond(true);
            left = cnode(new Or(left.node, right.node), Math.max(left.depth, right.depth) + 1, op);
        }
        return left;
    }

    /** @param afterConnective true when this AND-chain directly follows OR */
    private C andCond(boolean afterConnective) {
        C left = notCond(afterConnective);
        while (c.atWord("AND")) {
            Token op = c.advance();
            C right = notCond(true);
            left = cnode(new And(left.node, right.node), Math.max(left.depth, right.depth) + 1, op);
        }
        return left;
    }

    /** Whether the simple condition parsed last had a NOT of its own; a NOT in front of it is then an error. */
    private boolean lastSimpleHadNot;

    /** @param afterConnective true right after AND / OR, where abbreviated conditions are detected */
    private C notCond(boolean afterConnective) {
        if (c.atWord("NOT") && !startsRelationalOperator(1)) {
            Token not = c.advance();
            enter(not);
            try {
                lastSimpleHadNot = false;
                C inner = condPrimary(afterConnective);
                if (lastSimpleHadNot) {
                    throw new ParseException("NOT cannot precede a condition that has its own NOT; GnuCOBOL rejects it. "
                            + "Use parentheses: NOT (A NOT = B)", not.line(), not.column());
                }
                return cnode(new Not(inner.node), inner.depth + 1, not);
            } finally {
                recursion--;
            }
        }
        return condPrimary(afterConnective);
    }

    private C condPrimary(boolean afterConnective) {
        Token t = c.peek();
        // ZERO is not checked here: after AND / OR it may be the figurative operand of a full relation.
        if (afterConnective && (startsRelationalOperator(0) || t.isWord("NOT") && startsRelationalOperator(1)
                || t.isWord("POSITIVE") || t.isWord("NEGATIVE") || t.isWord("IS"))) {
            throw abbreviated(t);
        }
        if (t.isOperator("(") && parenthesizedCondition()) {
            Token open = c.advance();
            openParen(open);
            try {
                C inner = orCond();
                expectClose(open);
                lastSimpleHadNot = false;
                return inner;
            } finally {
                closeParen();
            }
        }
        Token start = c.peek();
        E left = addExpr();
        return simpleCondition(left, start, afterConnective);
    }

    private C simpleCondition(E left, Token start, boolean afterConnective) {
        int save = c.position();
        boolean is = c.acceptWord("IS");
        boolean not = false;
        if (c.atWord("NOT")) {
            c.advance();
            not = true;
        }
        lastSimpleHadNot = not;
        Token t = c.peek();
        if (isSignWord(t)) {
            c.advance();
            Sign sign = switch (t.text()) {
                case "POSITIVE" -> Sign.POSITIVE;
                case "NEGATIVE" -> Sign.NEGATIVE;
                default -> Sign.ZERO;
            };
            return new C(new SignCondition(left.node, sign, not), left.depth + 1);
        }
        RelOp op = relationalOperator();
        if (op == null) {
            if (afterConnective && !is && !not && c.position() == save) {
                throw abbreviated(start);
            }
            throw c.expected("a relational operator (=, >, <, >=, <=, EQUAL, GREATER, LESS) or a sign condition");
        }
        if (not) {
            op = negate(op);
        }
        E right = addExpr();
        return new C(new Relational(left.node, op, right.node), Math.max(left.depth, right.depth) + 1);
    }

    /** Consumes a relational operator and returns it, or returns null without consuming anything. */
    private RelOp relationalOperator() {
        Token t = c.peek();
        if (t.type() == TokenType.OPERATOR) {
            RelOp op = switch (t.text()) {
                case "=" -> RelOp.EQ;
                case ">" -> RelOp.GT;
                case "<" -> RelOp.LT;
                case ">=" -> RelOp.GE;
                case "<=" -> RelOp.LE;
                default -> null;
            };
            if (op != null) {
                c.advance();
            }
            return op;
        }
        if (t.isWord("EQUAL")) {
            c.advance();
            c.acceptWord("TO");
            return RelOp.EQ;
        }
        if (t.isWord("GREATER") || t.isWord("LESS")) {
            c.advance();
            c.acceptWord("THAN");
            if (c.atWord("OR") && c.peek(1).isWord("EQUAL")) {
                throw TokenCursor.unsupported(t, t.text() + " THAN OR EQUAL TO (use >= or <=)");
            }
            return t.isWord("GREATER") ? RelOp.GT : RelOp.LT;
        }
        return null;
    }

    private static RelOp negate(RelOp op) {
        return switch (op) {
            case EQ -> RelOp.NE;
            case NE -> RelOp.EQ;
            case GT -> RelOp.LE;
            case LE -> RelOp.GT;
            case LT -> RelOp.GE;
            case GE -> RelOp.LT;
        };
    }

    /** Whether the token at offset k (0 = current) starts a relational operator. */
    private boolean startsRelationalOperator(int k) {
        Token t = c.peek(k);
        if (t.type() == TokenType.OPERATOR) {
            return switch (t.text()) {
                case "=", ">", "<", ">=", "<=" -> true;
                default -> false;
            };
        }
        return t.isWord("EQUAL") || t.isWord("GREATER") || t.isWord("LESS");
    }

    private static boolean isSignWord(Token t) {
        return t.isWord("POSITIVE") || t.isWord("NEGATIVE") || t.isWord("ZERO");
    }

    private static UnsupportedFeatureException abbreviated(Token t) {
        return new UnsupportedFeatureException(
                "Abbreviated combined conditions (such as A = 1 OR 2) are not supported; repeat the subject",
                t.line(), t.column());
    }

    /**
     * Decides whether the '(' at the cursor opens a sub-condition or a sub-expression: it is a condition
     * when the tokens up to the matching ')' contain a relational operator, a sign test, or AND / OR / NOT.
     */
    private boolean parenthesizedCondition() {
        int depth = 0;
        for (int k = 0; ; k++) {
            Token t = c.peek(k);
            if (t.type() == TokenType.EOF || t.type() == TokenType.PERIOD) {
                return false;
            }
            if (t.isOperator("(")) {
                depth++;
            } else if (t.isOperator(")")) {
                depth--;
                if (depth == 0) {
                    return false;
                }
            } else if (t.type() == TokenType.OPERATOR) {
                switch (t.text()) {
                    case "=", ">", "<", ">=", "<=" -> {
                        return true;
                    }
                    default -> {
                    }
                }
            } else if (t.type() == TokenType.WORD) {
                switch (t.text()) {
                    case "EQUAL", "GREATER", "LESS", "AND", "OR", "NOT", "IS", "POSITIVE", "NEGATIVE" -> {
                        return true;
                    }
                    case "ZERO" -> {
                        Token prev = c.peek(k - 1);
                        if (prev.type() != TokenType.OPERATOR || prev.isOperator(")")) {
                            return true; // "A ZERO" sign condition
                        }
                    }
                    default -> {
                        if (Keywords.isVerb(t.text())) {
                            return false; // ran past the condition into a statement
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ nesting guards

    private void openParen(Token open) {
        if (parenDepth >= MAX_PAREN_DEPTH) {
            throw new ParseException("Parentheses are nested more than " + MAX_PAREN_DEPTH + " levels deep",
                    open.line(), open.column());
        }
        parenDepth++;
        enter(open);
    }

    private void closeParen() {
        parenDepth--;
        recursion--;
    }

    private void expectClose(Token open) {
        if (!c.atOperator(")")) {
            throw c.expected("')' to close the '(' at line " + open.line() + ", column " + open.column());
        }
        c.advance();
    }

    private void enter(Token at) {
        if (++recursion > MAX_TREE_DEPTH) {
            recursion--;
            throw tooDeep(at);
        }
    }

    private static ParseException tooDeep(Token at) {
        return new ParseException("Expression or condition is nested more than " + MAX_TREE_DEPTH + " levels deep",
                at.line(), at.column());
    }

    private static E node(Expression e, int depth, Token at) {
        if (depth > MAX_TREE_DEPTH) {
            throw tooDeep(at);
        }
        return new E(e, depth);
    }

    private static C cnode(Condition cond, int depth, Token at) {
        if (depth > MAX_TREE_DEPTH) {
            throw tooDeep(at);
        }
        return new C(cond, depth);
    }
}
