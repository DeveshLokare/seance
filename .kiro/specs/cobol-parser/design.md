# Design Document

## Overview

This spec builds the Séance **front end**: the Maven multi-module skeleton, six bundled sample programs, and the `seance-core` pipeline that turns fixed-format COBOL source text into a validated, immutable AST, plus a `CobolPrinter` that prints an AST back to normalized COBOL.

The pipeline is a sequence of pure, single-responsibility stages:

```
raw COBOL text
   │
   ▼  dev.seance.core.source
SourceNormalizer ── Normalized_Lines (code area + original line numbers)
   │
   ▼  dev.seance.core.lexer
Lexer ─────────── Token stream (type, text, line, column) + EOF
   │
   ▼  dev.seance.core.parser  (uses PicParser)
Parser ────────── Program AST (records + sealed interfaces)
   │
   ▼  dev.seance.core.semantic
SymbolTable + Validator ── validated Program (unchanged on success)

AST  ──► CobolPrinter ──► normalized fixed-format COBOL text
```

`FrontEnd` is the single entry point that chains `SourceNormalizer → Lexer → Parser`. The caller then runs the `Validator`. Everything is deterministic; the LLM is never involved (product principle 2).

### Design goals and the rules that drive them

- **Correctness over coverage** (product principle 1): any construct outside the Supported_Subset in `cobol-semantics.md` produces an `UnsupportedFeatureException` naming the construct and its line/column. The parser never guesses or silently skips.
- **Binding steering**: the Supported_Subset, fixed-format rules, and exception types in `.kiro/steering/` are fixed. This design does not extend them. Where this document and `cobol-semantics.md` disagree, `cobol-semantics.md` wins; GnuCOBOL wins over both.
- **Accurate locations**: every stage preserves `Original_Line_Number` and `Original_Column` so every error points at the exact source position (Req 19).
- **Robustness**: on any input up to 50 KB the front end returns a `Program` or throws a `SeanceException` subtype — never any other exception and never a hang (Req 20).
- **Tech constraints** (`tech.md`): Java 21 (records, sealed interfaces, pattern-matching `switch`), hand-written lexer + recursive-descent parser (no ANTLR), `BigDecimal` only, no Lombok, `seance-core` has no Spring dependency.

### Research notes informing the design

- **Fixed-format column model** (`cobol-semantics.md`, source format): columns 1–6 sequence area (ignored), column 7 indicator (`*` `/` `D`/`d` comment, `-` continuation → unsupported), columns 8–72 code, rest ignored. This is encoded directly in `SourceNormalizer`; later stages never see columns.
- **Recursive descent for COBOL expressions/conditions**: COBOL arithmetic precedence (`**` > unary minus > `* /` > `+ -`, left-associative except right-associative `**`) and condition precedence (`NOT` > `AND` > `OR`) map cleanly onto a layered recursive-descent grammar (one method per precedence level). This avoids a parser generator (ANTLR is forbidden) and keeps error positions precise.
- **Scope-terminator handling**: COBOL closes all open `IF`s at a sentence-ending period, while inline `PERFORM` must be closed by `END-PERFORM` and may not contain a bare period. The parser tracks an explicit open-block stack to implement these rules (see "Sentences and scope terminators").
- **Round-trip as the central correctness lever**: a printer that parenthesizes to preserve evaluation order lets a single property (parse∘print = identity on structure) exercise the whole grammar, which is far stronger than enumerating statement forms by hand. jqwik (in `tech.md`) supplies the generators.

## Architecture

### Module layout (Req 1, `structure.md`)

Parent `pom.xml` (packaging `pom`, Java release 21) with `dependencyManagement` for JUnit 5, AssertJ, jqwik, and the Spring Boot BOM. Three modules:

| Module | Role in this spec | Dependencies |
|---|---|---|
| `seance-runtime` | Zero-dependency library for generated Java. **No production classes yet** — builds as an empty placeholder. | none (test scope only) |
| `seance-core` | The entire front-end pipeline delivered by this spec. | `seance-runtime` at **test scope only**; no Spring |
| `seance-web` | Spring Boot app. **No production classes yet** — builds as an empty placeholder. | `seance-core` |

Dependency direction is strictly `seance-web → seance-core → seance-runtime (test)`. `mvn -q clean verify` must pass with the two outer modules empty (Req 1.7). Tests needing `cobc` are tagged `@Tag("cobc")` and self-skip via a JUnit assumption when `cobc` is absent (Req 1.9).

### Package responsibilities inside `seance-core`

```
dev.seance.core
├── source     SourceNormalizer, NormalizedLine
├── lexer       Lexer, Token, TokenType
├── ast         Program, DataItem, Paragraph, Statement (sealed), Expression (sealed),
│               Condition (sealed), TypedPic (sealed), Value (sealed), AstEquality
├── parser       FrontEnd, Parser, PicParser
├── semantic    SymbolTable, Validator
├── print        CobolPrinter
└── (root)       SeanceException, ParseException, UnsupportedFeatureException
```

`SeanceException` and its subtypes live at the package root of `seance-core` so every stage can throw them. (`TranslationException` is declared by the translator spec and is out of scope here.)

### Data flow between stages

1. **SourceNormalizer** consumes the raw `String` and yields `List<NormalizedLine>`, each carrying the code-area text and its `Original_Line_Number`. Column mapping is implicit: code-area offset `k` → `Original_Column 8 + k`.
2. **Lexer** consumes `List<NormalizedLine>` and yields `List<Token>` ending in a single `EOF` token. Each token carries type, text, line, and the column of its first character.
3. **Parser** consumes `List<Token>`, using **PicParser** for PIC strings, and yields a `Program`.
4. **Validator** consumes the `Program`, builds a `SymbolTable`, checks semantic rules, and returns the `Program` unchanged on success.
5. **CobolPrinter** consumes a `Program` and yields normalized fixed-format text (used by the round-trip/idempotence properties and, later, the UI).

## Components and Interfaces

All signatures are illustrative Java 21. Records are immutable; `seance-core` uses no Lombok and no Spring.

### SourceNormalizer (`dev.seance.core.source`) — Req 4

```java
public final class SourceNormalizer {
    /** Split on \r\n | \n | \r, strip sequence area + past col 72,
     *  drop comment lines, map columns. Throws on tabs, bad indicator, continuation. */
    public List<NormalizedLine> normalize(String source);
}
public record NormalizedLine(String code, int originalLineNumber) {}
```

Rules: split on `\r\n`, `\n`, or `\r`; discard columns 1–6 and everything after column 72; a line shorter than 7 chars is blank; indicator `*` `/` `D` `d` → comment (excluded); `-` → `UnsupportedFeatureException` (continuation lines) at col 7; any other non-space indicator → `ParseException` at col 7; a tab anywhere → `ParseException` at the tab's line/column (first tab). Each kept `NormalizedLine` records its original line number; offset `k` in `code` maps to original column `8 + k`.

### Lexer, Token, TokenType (`dev.seance.core.lexer`) — Req 5

```java
public enum TokenType { WORD, NUMERIC_LITERAL, ALPHANUMERIC_LITERAL, OPERATOR, PERIOD, EOF }

public record Token(TokenType type, String text, int line, int column) {}

public final class Lexer {
    public List<Token> tokenize(List<NormalizedLine> lines); // always ends with one EOF token
}
```

- **Word**: letters/digits/hyphens, at least one letter, not starting/ending with hyphen; text normalized to upper case.
- **Numeric literal**: optional `+`/`-`, digits, optional `.`digits. More than 18 digits → `UnsupportedFeatureException`.
- **Alphanumeric literal**: `'...'` or `"..."`; content case preserved; doubled delimiter (`''` / `""`) inside → one delimiter; unterminated before line end → `ParseException` at the opening delimiter.
- **Operators**: `+ - * / ** ( ) = > < >= <=` (maximal munch: `**`, `>=`, `<=` before single chars).
- **Period**: separator token only when followed by whitespace or end of a normalized line (so `3.14` stays one numeric literal).
- Any character starting no token → `ParseException` naming the character at its line/column.

Keyword recognition is **not** in the lexer: COBOL keywords are context-sensitive words, so the parser decides whether a `WORD` is a verb, clause, or identifier. This keeps the lexer small and avoids reserving names the subset allows as identifiers.

### PicParser (`dev.seance.core.parser`) — Req 6

```java
public final class PicParser {
    /** picString with the source position of the PIC literal for error reporting. */
    public TypedPic parse(String picString, int line, int column);
}
```

Accepts numeric PICs (optional leading `S`, `9`s, at most one `V`, `9`s) and alphanumeric PICs (`X`s), with repetition `9(n)`/`X(n)` expandable and mixable, case-insensitive. Produces a `TypedPic` (see Data Models). Error branches: unknown symbol / misplaced or duplicate `S`/`V` / `X` mixed with `9S V` / >18 total digits → `UnsupportedFeatureException`; zero repetition count / unclosed paren / non-digit count / zero digit positions → `ParseException`. All at the PIC string's line/column.

### FrontEnd and Parser (`dev.seance.core.parser`) — Reqs 7–16, 18

```java
public final class FrontEnd {
    /** SourceNormalizer -> Lexer -> Parser. Returns an unvalidated Program. */
    public Program parse(String source);
}

public final class Parser {
    public Program parse(List<Token> tokens);
}
```

The recursive-descent `Parser` is organized division by division: `IDENTIFICATION` (PROGRAM-ID, skip ignorable paragraphs), `ENVIRONMENT` (skip CONFIGURATION, reject INPUT-OUTPUT), `DATA` (WORKING-STORAGE entries → `DataItem` tree via level nesting), `PROCEDURE` (leading statements, then paragraphs). Expressions and conditions use one method per precedence level. The parser maintains an **open-block stack** for `IF`/inline-`PERFORM` scope handling (below).

### SymbolTable and Validator (`dev.seance.core.semantic`) — Req 17

```java
public final class SymbolTable {
    public SymbolTable(Program program); // indexes DataItems + Paragraphs by upper-case name
    public Optional<DataItem> dataItem(String name);
    public boolean isParagraph(String name);
}
public final class Validator {
    public Program validate(Program program); // returns same instance on success, else throws
}
```

The `Validator` walks the AST after `SymbolTable` construction and enforces Req 17: unknown names, duplicate names, group-item misuse, unknown paragraph targets, recursive `PERFORM` cycles, non-negative-integer `**` exponents, numeric/alphanumeric operand misuse, illegal MOVE type combinations, and VALUE/PIC type agreement. On success it returns the input `Program` unchanged (Req 17.13).

### CobolPrinter (`dev.seance.core.print`) — Req 18

```java
public final class CobolPrinter {
    public String print(Program program); // normalized fixed-format COBOL text
}
```

Emits IDENTIFICATION (+ PROGRAM-ID), DATA/WORKING-STORAGE (when the program has data items), and PROCEDURE. Every line keeps a blank sequence area, a blank indicator, and code within column 72; keywords/identifiers upper case; alphanumeric literals in original case with delimiters doubled; every `IF` closed with `END-IF` and every inline `PERFORM` with `END-PERFORM`; parentheses added wherever needed to preserve the AST's evaluation order. The printer is the counterpart to the parser that makes the round-trip and idempotence properties meaningful.

## Data Models

### Grammar of the supported subset (EBNF)

This EBNF describes the token-level grammar the `Parser` accepts. Terminals in UPPER CASE are COBOL words (case-insensitive in source); `word`, `int`, `number`, `string` are lexer token classes. It covers exactly the Supported_Subset — no more.

```ebnf
program        = ident-div , [ env-div ] , [ data-div ] , proc-div ;

ident-div      = "IDENTIFICATION" , "DIVISION" , "." ,
                 "PROGRAM-ID" , [ "." ] , word , "." ,
                 { ignorable-para } ;
ignorable-para = ( "AUTHOR" | "INSTALLATION" | "DATE-WRITTEN"
                 | "DATE-COMPILED" | "SECURITY" | "REMARKS" ) , "." , { ? any token until next header ? } ;

env-div        = "ENVIRONMENT" , "DIVISION" , "." , [ config-section ] ;
config-section = "CONFIGURATION" , "SECTION" , "." , { ? skipped tokens ? } ;
(* INPUT-OUTPUT SECTION => UnsupportedFeatureException *)

data-div       = "DATA" , "DIVISION" , "." , [ ws-section ] ;
ws-section     = "WORKING-STORAGE" , "SECTION" , "." , { data-entry } ;
data-entry     = level , ( "FILLER" (*=>unsupported*) | word ) ,
                 [ pic-clause ] , [ value-clause ] , [ usage-clause ] , "." ;
level          = int ;                         (* 01, 05..49, 77 *)
pic-clause     = ( "PIC" | "PICTURE" ) , [ "IS" ] , pic-string ;
value-clause   = "VALUE" , [ "IS" ] , ( number | string | figurative ) ;
figurative     = "ZERO" | "ZEROS" | "ZEROES" | "SPACE" | "SPACES" ;
usage-clause   = [ "USAGE" ] , "DISPLAY" ;

proc-div       = "PROCEDURE" , "DIVISION" , "." ,
                 { sentence } , { paragraph } ;
paragraph      = word , "." , { sentence } ;
sentence       = { statement } , "." ;

statement      = move | add | subtract | multiply | divide | compute
               | if | perform | display | accept
               | "STOP" , "RUN" | "GOBACK" | "CONTINUE" ;

move           = "MOVE" , operand , "TO" , identifier , { identifier } ;
add            = "ADD" , operand , { operand } ,
                 ( "TO" , round-target , { round-target }
                 | "GIVING" , round-target ) ;
subtract       = "SUBTRACT" , operand , { operand } , "FROM" ,
                 ( round-target
                 | identifier , "GIVING" , round-target ) ;
multiply       = "MULTIPLY" , operand , "BY" ,
                 ( round-target | identifier , "GIVING" , round-target ) ;
divide         = "DIVIDE" , operand ,
                 ( "INTO" , ( round-target | identifier , "GIVING" , round-target )
                 | "BY" , operand , "GIVING" , round-target ) ;
round-target   = identifier , [ "ROUNDED" ] ;
compute        = "COMPUTE" , identifier , [ "ROUNDED" ] , "=" , expression ;

if             = "IF" , condition , [ "THEN" ] ,
                 statement-list , [ "ELSE" , statement-list ] ,
                 ( "END-IF" | ? sentence period closes it ? ) ;
statement-list = { statement } ;

perform        = "PERFORM" , ( perform-out | perform-inline ) ;
perform-out    = word ,
                 [ operand , "TIMES"
                 | perform-until
                 | perform-varying ] ;
perform-inline = ( operand , "TIMES"
                 | perform-until
                 | perform-varying ) , statement-list , "END-PERFORM" ;
perform-until  = [ "WITH" , "TEST" , "BEFORE" ] , "UNTIL" , condition ;
perform-varying= "VARYING" , identifier , "FROM" , operand ,
                 "BY" , operand , [ "WITH" , "TEST" , "BEFORE" ] , "UNTIL" , condition ;

display        = "DISPLAY" , display-op , { display-op } ,
                 [ [ "WITH" ] , "NO" , "ADVANCING" ] ;
display-op     = identifier | number | string | figurative ;
accept         = "ACCEPT" , identifier ;

expression     = add-expr ;
add-expr       = mul-expr , { ( "+" | "-" ) , mul-expr } ;
mul-expr       = unary-expr , { ( "*" | "/" ) , unary-expr } ;
unary-expr     = [ "-" ] , power-expr ;
power-expr     = primary , [ "**" , unary-expr ] ;     (* right-assoc *)
primary        = number | identifier | "(" , expression , ")" ;

condition      = or-cond ;
or-cond        = and-cond , { "OR" , and-cond } ;
and-cond       = not-cond , { "AND" , not-cond } ;
not-cond       = [ "NOT" ] , cond-primary ;
cond-primary   = "(" , condition , ")" | relational | sign-cond ;
relational     = expression , rel-op , expression ;
rel-op         = [ "IS" ] , [ "NOT" ] ,
                 ( "=" | ">" | "<" | ">=" | "<="
                 | "EQUAL" , [ "TO" ]
                 | "GREATER" , [ "THAN" ]
                 | "LESS" , [ "THAN" ] ) ;
sign-cond      = expression , [ "IS" ] , [ "NOT" ] ,
                 ( "POSITIVE" | "NEGATIVE" | "ZERO" ) ;

operand        = identifier | number ;
identifier     = word ;
pic-string     = word-or-symbols ;   (* delivered to PicParser *)
```

Anything matching none of these forms is rejected: a statement-initial word that is a known unsupported verb (EVALUATE, GO, ALTER, STRING, UNSTRING, INSPECT, CALL, COPY, OPEN, CLOSE, READ, WRITE, REWRITE, DELETE, START, SEARCH, SET, INITIALIZE, EXIT) → `UnsupportedFeatureException`; any other unknown statement-initial word → `ParseException` (Req 16).

### AST type hierarchy (`dev.seance.core.ast`) — Req 7

All nodes are immutable records; the sealed interfaces give exhaustive pattern-matching `switch` in the parser, validator, printer, and (later) translator.

```java
public record Program(
        String programId,
        List<DataItem> workingStorage,   // source order
        List<Statement> leadingStatements,
        List<Paragraph> paragraphs,       // source order
        int line) {}

public record DataItem(
        int level,
        String name,                      // upper case
        Optional<TypedPic> pic,           // empty => Group_Item
        Optional<Value> value,            // empty => no VALUE clause
        List<DataItem> children,          // source order
        int line) {}

public record Paragraph(String name, List<Statement> statements, int line) {}

// ---- PIC ----
public sealed interface TypedPic permits NumericPic, AlphanumericPic {}
public record NumericPic(int intDigits, int decDigits, boolean signed) implements TypedPic {}
public record AlphanumericPic(int length) implements TypedPic {}

// ---- VALUE ----
public sealed interface Value permits NumericValue, StringValue, FigurativeValue {}
public record NumericValue(java.math.BigDecimal value) implements Value {}   // BigDecimal only
public record StringValue(String value) implements Value {}
public enum Figurative { ZERO, SPACE }
public record FigurativeValue(Figurative kind) implements Value {}

// ---- Statements ----
public sealed interface Statement
        permits Move, AddTo, AddGiving, SubtractFrom, SubtractGiving,
                MultiplyBy, MultiplyGiving, DivideInto, DivideIntoGiving,
                DivideByGiving, Compute, If, Perform, Display, Accept,
                StopRun, Goback, Continue {
    int line();            // Original_Line_Number of the first token
    String statementText(); // Statement_Text per requirements glossary
}

public record RoundTarget(String name, boolean rounded) {}  // receiving operand + ROUNDED flag (Req 7.6)

public record Move(Operand source, List<String> targets, int line, String statementText) implements Statement {}
public record AddTo(List<Operand> addends, List<RoundTarget> targets, int line, String statementText) implements Statement {}
public record AddGiving(List<Operand> addends, RoundTarget giving, int line, String statementText) implements Statement {}
public record SubtractFrom(List<Operand> subtrahends, RoundTarget target, int line, String statementText) implements Statement {}
public record SubtractGiving(List<Operand> subtrahends, Operand minuend, RoundTarget giving, int line, String statementText) implements Statement {}
public record MultiplyBy(Operand multiplier, RoundTarget target, int line, String statementText) implements Statement {}
public record MultiplyGiving(Operand a, Operand b, RoundTarget giving, int line, String statementText) implements Statement {}
public record DivideInto(Operand divisor, RoundTarget target, int line, String statementText) implements Statement {}
public record DivideIntoGiving(Operand divisor, Operand dividend, RoundTarget giving, int line, String statementText) implements Statement {}
public record DivideByGiving(Operand dividend, Operand divisor, RoundTarget giving, int line, String statementText) implements Statement {}
public record Compute(String target, boolean rounded, Expression expr, int line, String statementText) implements Statement {}
public record If(Condition condition, List<Statement> thenBranch, List<Statement> elseBranch, int line, String statementText) implements Statement {}
public record Display(List<DisplayOperand> operands, boolean noAdvancing, int line, String statementText) implements Statement {}
public record Accept(String target, int line, String statementText) implements Statement {}
public record StopRun(int line, String statementText) implements Statement {}
public record Goback(int line, String statementText) implements Statement {}
public record Continue(int line, String statementText) implements Statement {}

// PERFORM: one record with a sealed "kind" covering out-of-line and inline forms
public record Perform(Optional<String> paragraph, PerformKind kind,
                      List<Statement> inlineBody, int line, String statementText) implements Statement {}
public sealed interface PerformKind permits PerformOnce, PerformTimes, PerformUntil, PerformVarying {}
public record PerformOnce() implements PerformKind {}
public record PerformTimes(Operand count) implements PerformKind {}
public record PerformUntil(Condition until) implements PerformKind {}
public record PerformVarying(String control, Operand from, Operand by, Condition until) implements PerformKind {}
// paragraph present + empty inlineBody => out-of-line; empty paragraph + inlineBody => inline

// ---- Expressions ----
public sealed interface Expression permits NumberLiteral, Identifier, UnaryMinus, BinaryOp {}
public record NumberLiteral(java.math.BigDecimal value) implements Expression {}
public record Identifier(String name) implements Expression {}
public record UnaryMinus(Expression operand) implements Expression {}
public enum BinOp { ADD, SUB, MUL, DIV, POW }
public record BinaryOp(BinOp op, Expression left, Expression right) implements Expression {}

// ---- Conditions ----
public sealed interface Condition permits Relational, SignCondition, Not, And, Or {}
public enum RelOp { EQ, NE, GT, LT, GE, LE }
public record Relational(Expression left, RelOp op, Expression right) implements Condition {}
public enum Sign { POSITIVE, NEGATIVE, ZERO }
public record SignCondition(Expression operand, Sign sign, boolean negated) implements Condition {}
public record Not(Condition inner) implements Condition {}
public record And(Condition left, Condition right) implements Condition {}
public record Or(Condition left, Condition right) implements Condition {}

// operands shared by statements
public sealed interface Operand permits Identifier, NumberLiteral {}        // numeric/identifier sending operand
public sealed interface DisplayOperand permits Identifier, NumberLiteral, StringLiteral, FigurativeOperand {}
public record StringLiteral(String value) implements DisplayOperand {}
public record FigurativeOperand(Figurative kind) implements DisplayOperand {}
```

Notes:
- The long relational forms (`EQUAL TO`, `GREATER THAN`, `LESS THAN`, with optional `IS`/`NOT`) parse into the **same** `Relational`/`RelOp` nodes as the symbolic forms (Req 7.9), so the AST has one representation per meaning.
- `BigDecimal` is the only numeric carrier (`tech.md`): `NumericValue` and `NumberLiteral` hold `BigDecimal`.
- Position fields (`line`) and `statementText` are carried for diagnostics and for the translator, but are **ignored** by structural equality.

### Position-insensitive structural equality (Req 7.10)

`AstEquality.equal(Program a, Program b)` compares two ASTs while ignoring `line` numbers, original columns, and `statementText`. It is a deep structural comparison that, for every `Statement`/`Expression`/`Condition`/`DataItem` node, compares the semantic fields only. This is the oracle for the round-trip, comment-insensitivity, sequence-area, and case-insensitivity properties. Record `equals` is **not** used for the oracle (records include `line`/`statementText` in `equals`); `AstEquality` deliberately excludes them.

### Sentences and scope terminators

The parser keeps an explicit **open-block stack** while parsing a `PROCEDURE DIVISION` sentence:

- An `IF` pushes an open-IF frame when its header is read; it is popped when `END-IF` is seen or when a sentence-ending period closes it.
- An inline `PERFORM` pushes an open-PERFORM frame; it is popped only by `END-PERFORM`.
- **Period rule** (Req 10.4): a period that ends a sentence closes **every** open `IF` frame still on the stack. It does **not** close an inline `PERFORM`.
- **Period inside inline PERFORM** (Req 10.7): if a period is encountered while an inline-`PERFORM` frame is open (before its `END-PERFORM`), the parser throws `ParseException` at the period.
- **`ELSE` attachment** (Req 13.2): an `ELSE` attaches to the innermost open `IF` frame that has no `ELSE` yet.
- **Unmatched terminators** (Req 10.8): `END-IF` or `END-PERFORM` with no matching open frame → `ParseException` at the terminator.

Because inline `PERFORM` cannot contain a bare period, an inline-`PERFORM` frame guarantees its body is delimited purely by `END-PERFORM`, while `IF` scoping is resolved by the period-closes-all rule. This matches `cobol-semantics.md` ("A period closes all open IFs in the sentence").

## Correctness Properties

*A property is a characteristic or behavior that should hold true across all valid executions of a system-essentially, a formal statement about what the system should do. Properties serve as the bridge between human-readable specifications and machine-verifiable correctness guarantees.*

### Property 1: Parse-print round trip

*For any* valid `Program` AST produced by the valid-AST generator, running `CobolPrinter.print` and then `FrontEnd.parse` on the result yields a `Program` that is structurally equal (per `AstEquality`, ignoring line numbers, columns, and statement text) to the original.

**Validates: Requirements 18.6, 7.9, 7.10, 12.2, 12.3, 12.4, and the parser/printer coverage of Requirements 8–16**

### Property 2: Print idempotence

*For any* valid `Program` AST, let `t1 = print(ast)`; then `print(parse(t1))` produces text identical to `t1`.

**Validates: Requirements 18.7**

### Property 3: Robustness / totality

*For any* input string up to 50 KB (arbitrary bytes and mutated-valid source), running `FrontEnd.parse` followed by `Validator.validate` either returns a `Program` or throws a `SeanceException` subtype whose `line` is at least 1; no other `Throwable` ever escapes, and each case completes within a bounded per-case time budget (no hang).

**Validates: Requirements 20.1, 20.2, 20.3, 19.1**

### Property 4: Comment insensitivity

*For any* valid `Program` AST, inserting `*`-indicator comment lines at arbitrary line positions in `print(ast)` and re-parsing yields a `Program` structurally equal to the one parsed from the un-commented text (per `AstEquality`).

**Validates: Requirements 20.4**

### Property 5: Sequence-area and past-column-72 insensitivity

*For any* valid `Program` AST, overwriting the sequence area (columns 1–6) of any lines of `print(ast)` and/or appending arbitrary text after column 72 of any lines, then re-parsing, yields a `Program` structurally equal to the original (per `AstEquality`).

**Validates: Requirements 20.5**

### Property 6: PIC parsing fidelity

*For any* PIC string produced by the PIC generator, `PicParser.parse` returns a `TypedPic` whose kind (numeric vs alphanumeric), integer digit count, decimal digit count, signed flag, and length match the values the generator used to build the string.

**Validates: Requirements 20.6, 6.1, 6.2, 6.3, 6.4**

### Property 7: Case insensitivity

*For any* valid `Program` AST, changing the letter case of characters outside alphanumeric literals in `print(ast)` and re-parsing yields a `Program` structurally equal to the original (per `AstEquality`).

**Validates: Requirements 20.7**

### Property 8: Validator accepts valid programs unchanged

*For any* valid `Program` AST from the valid-AST generator, `Validator.validate` returns without throwing and returns a `Program` structurally equal to its input (the validator neither rejects valid programs nor mutates them).

**Validates: Requirements 17.13**

### Generators and the equality oracle

- **Valid-AST generator** (`arbitraryProgram`): builds a `Program` whose constructs all lie in the Supported_Subset and that the `Validator` accepts. It generates: a PROGRAM-ID; a `DataItem` tree (levels 01/77 at top, 05–49 nested, group vs elementary, numeric/alphanumeric/signed/decimal PICs, optional type-consistent VALUE); a set of named paragraphs; and statements drawn from **every** supported form, with expressions and conditions nested to a bounded depth. Identifier references are chosen from the declared data items, PERFORM targets from declared paragraphs, and the PERFORM reference graph is kept acyclic so generated programs are semantically valid. This single generator drives Properties 1, 2, 4, 5, 7, and 8, which is why it must cover the whole grammar.
- **PIC generator** (`arbitraryPic`): picks numeric vs alphanumeric, then for numeric chooses `signed`, `intDigits ≥ 0`, `decDigits ≥ 0` with total ≤ 18 and at least one digit; renders using a random mix of single symbols and `(n)` repetition in random (valid) case. It returns both the rendered string and the intended counts so Property 6 can compare.
- **Arbitrary-text generator** (`arbitraryText`): a mix of (a) uniformly random strings and random ASCII/Unicode up to 50 KB, (b) valid printed programs with random single-character mutations (insert/delete/replace, including stray indicators, tabs, unterminated literals, oversized numeric literals), and (c) truncations of valid programs. Drives Property 3.
- **Mutators** for Properties 4, 5, 7 operate on the *printed text* of a valid program: insert comment lines; overwrite columns 1–6 and append tails past column 72; and re-case characters outside alphanumeric-literal spans. Each mutator preserves fixed-format column positions of the code area so the only intended change is cosmetic.
- **Equality oracle**: `AstEquality.equal` (above) is used for all structural comparisons so that differences in line numbers, columns, and statement text never cause a property to fail.

## Error Handling

### Exception hierarchy (`tech.md`, Req 19)

```
SeanceException(String message, int line, int column)   // base
├── ParseException             // malformed source + semantic errors that are not unsupported features
└── UnsupportedFeatureException // source uses a construct outside the Supported_Subset
```

(`TranslationException` also extends `SeanceException` but belongs to the translator spec and is not thrown here.) The web layer later maps these to HTTP 422 JSON `{error, line, column}`; this spec only guarantees the exception carries a non-empty message and 1-based line/column.

### Which exception, where

| Stage | `ParseException` (malformed / semantic) | `UnsupportedFeatureException` (outside subset) |
|---|---|---|
| SourceNormalizer | bad indicator char (col 7); tab character | continuation line `-` (col 7) |
| Lexer | unterminated literal; unknown character | numeric literal > 18 digits |
| PicParser | zero/non-digit/ unclosed repetition count; zero digit positions | unknown symbol; misplaced/duplicate `S`/`V`; `X` mixed with `9/S/V`; > 18 digits |
| Parser | missing keyword/operand; unbalanced parens; two ELSE; period inside inline PERFORM; unmatched END-IF/END-PERFORM; nesting > 100; missing IDENTIFICATION/PROGRAM-ID; non-period-terminated entry; unknown statement verb | INPUT-OUTPUT SECTION; non-WORKING-STORAGE data section; 66/88/OCCURS/REDEFINES/COMP/FILLER; USAGE ≠ DISPLAY; group VALUE; PROCEDURE SECTION / USING / RETURNING; ON SIZE ERROR / REMAINDER; THRU / TEST AFTER / VARYING AFTER; ACCEPT FROM; DISPLAY UPON; FUNCTION; abbreviated combined conditions; known unsupported verbs (EVALUATE, GO, …); COPY |
| Validator | unknown identifier; duplicate name; unknown paragraph; alnum/numeric operand misuse; bad VALUE/PIC agreement | group-item misuse; recursive PERFORM; non-integer/negative `**` exponent; illegal MOVE type combinations |

### Strategy: fail-fast, first error in source order

The front end is **fail-fast**: each stage throws on the first problem it meets, and because stages run left to right over tokens in source order, the thrown error is the first error in source order (Req 19.6). Errors are **not** collected — a single, precise, first-in-order diagnostic matches the product principle ("a clear error naming the construct and its line number") and keeps the contract simple.

### Location accuracy (Req 19.2–19.5)

Every stage threads `Original_Line_Number`/`Original_Column` through `NormalizedLine` and `Token`, so every exception's line ≥ 1 and column ≥ 1 point at the offending source position. EOF-before-required-element errors report the position just after the last token, or line 1/column 1 when there are no tokens (Req 19.4). Messages always include the offending token text or the construct name, and for unexpected-token `ParseException`s, a description of what was expected (Req 19.5).

### Robustness guarantee (Req 20.1–20.3)

Two mechanisms ensure the front end never throws a foreign exception and never hangs:

1. **Exception boundary**: `FrontEnd.parse` and `Validator.validate` wrap their bodies so that any `RuntimeException`/`Error` that is **not** a `SeanceException` (e.g. an unexpected `IndexOutOfBounds` from a parser bug) is caught at the boundary and rethrown as a `ParseException` with a safe line/column (defaulting to the current token position, else line 1/column 1). This upholds Req 20.2 even if an internal invariant is violated. `StackOverflowError` from deeply nested input is prevented earlier by the explicit depth limit (Property via Req 12.7), so recursion stays bounded.
2. **Termination by construction**: every stage is a single forward pass with no unbounded back-tracking; the parser always consumes a token or throws, so it cannot loop. The 50 KB input cap plus the ≤ 100 parenthesis-nesting limit bound the work. The robustness property (Property 3) additionally runs each generated case under a per-case time budget to catch any accidental non-termination in CI, and the performance test (below) measures the real bound.

Property 3 is the executable statement of this guarantee.

## Testing Strategy

### Dual approach

- **Property tests** (jqwik, `<ClassName>Properties`, ≥ 100 tries each) verify the universal invariants in the Correctness Properties section.
- **Unit/example tests** (JUnit 5 + AssertJ, `<ClassName>Test`) verify specific forms, each error branch, and the per-construct rejection paths that are not naturally universal.

Property tests carry a tag comment referencing the design property, format: **Feature: cobol-parser, Property {number}: {property_text}**. Each correctness property is implemented by a **single** jqwik property method.

### Property test placement (Req 22.2)

| Property | Test class |
|---|---|
| 1 Round trip, 2 Idempotence | `CobolPrinterProperties` |
| 3 Robustness | `FrontEndProperties` |
| 4 Comment insensitivity, 5 Sequence-area, 7 Case insensitivity | `FrontEndProperties` |
| 6 PIC fidelity | `PicParserProperties` |
| 8 Validator accepts valid | `ValidatorProperties` |

### Unit/example tests (Req 22.1, 22.3)

- `SourceNormalizerTest`, `LexerTest`, `PicParserTest`, `ParserTest`, `SymbolTableTest`, `ValidatorTest`, `CobolPrinterTest` — one per component (Req 22.1).
- Per-statement-form and per-condition-form example tests mapping input text → expected AST node (Reqs 8–16).
- At least one test per Unsupported_Construct named in Reqs 8–17 asserting `UnsupportedFeatureException` with the expected line and column (Req 22.3).
- `AstEqualityTest`: equal trees compare equal; trees differing only in line/column/statement text compare equal; genuinely different trees compare unequal (Req 7.10).
- Error-reporting examples: first-error-in-source-order, EOF-names-expected-element (Req 19.4, 19.6).

### Sample suite and coverage (Req 3, 22.4)

- Six samples under `samples/`: `simple-interest`, `compound-interest`, `payroll`, `grade-calculator`, `savings-goal`, `tax-calculator`, each as `<name>.cbl` (fixed format, subset only) + `<name>.md` (title + one-line description). Each feature mandated by Req 3.6–3.10 lives in its named sample.
- `SampleSuiteTest` (integration): run `FrontEnd` + `Validator` on every `.cbl`, assert a `Program` with zero errors (Req 3.14, 22.4).
- `SampleCoverageTest`: scan the parsed sample ASTs and assert that, taken together, they contain **every** statement form, PERFORM variant, `DISPLAY ... WITH NO ADVANCING`, `STOP RUN`, `GOBACK`, `CONTINUE`, every relational and sign condition form, `AND`/`OR`/`NOT`, parenthesized conditions, every arithmetic variant, and the required data-item forms and VALUE forms (Req 3.11, 3.12, 3.16). The test fails if any required form is missing.
- `@Tag("cobc")` test compiling each sample with `cobc -x`, self-skipping when `cobc` is absent (Req 3.15, 1.9).

### Performance (Req 21)

`FrontEndPerformanceTest` generates one valid 1,000-line program from the Supported_Subset, runs the full `FrontEnd` + `Validator` pipeline 5 warm-up times then 10 measured times in the same JVM, and asserts the **median** run is under 500 ms (Req 21.1, 21.2). This is an example/benchmark test, not a jqwik property, because the bound is a deterministic timing assertion rather than an input-varied invariant. The 2-second robustness bound (Req 20.3) is separately guarded inside Property 3's per-case budget.

### Property-based testing workflow (`tech.md`, Req 22.5)

When a jqwik property finds a counterexample: first add it as a plain `@Example` regression test reproducing the counterexample, then fix the code, then add a one-line entry under "Property-based testing: bugs caught" in `KIRO_NOTES.md`.

### Build and housekeeping checks (Reqs 1, 2)

- POM-structure test asserting the three modules, Java release 21, and managed versions for JUnit 5, AssertJ, jqwik, and the Spring Boot BOM.
- `mvn -q clean verify` passes with `seance-runtime` and `seance-web` empty; `mvn test -DexcludedGroups=cobc` runs all non-`cobc` tests.
- `.gitignore` ignores `target/`, IDE metadata (IntelliJ/Eclipse/VS Code), `.class` files, and OS metadata, while leaving `.kiro/` and everything beneath it tracked (Req 2.1, 2.2).
- `KIRO_NOTES.md` contains the level-2 headings "Spec-driven development", "Steering", "Hooks", "Property-based testing: bugs caught", "MCP", in that order; the final task adds a "Spec-driven development" entry summarizing how this spec was structured (Req 2.3, 2.4).
