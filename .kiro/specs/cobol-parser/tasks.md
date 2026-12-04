# Implementation Plan: cobol-parser

## Overview

This plan builds the Séance front end in Java 21, following the pipeline order in the design: Maven skeleton and housekeeping files, then `SourceNormalizer` → `Lexer` → `PicParser` → AST → `Parser` (data division first, then procedure division statements in groups) → samples → `SymbolTable`/`Validator` → `CobolPrinter` → jqwik property tests → sample-suite integration, performance, and error-reporting tests.

Every task is sized for one focused session and is complete only when `mvn -q clean verify` passes in the repository root (or `mvn test -DexcludedGroups=cobc` if `cobc` is not installed locally, per `tech.md`). Tests are required; no task is optional. The steering documents in `.kiro/steering/` are binding, and no task extends the Supported_Subset.

## Tasks

- [x] 1. Project skeleton and housekeeping
  - [x] 1.1 Create the Maven multi-module build
    - Create parent `pom.xml` with packaging `pom`, `maven.compiler.release` 21, and modules `seance-runtime`, `seance-core`, `seance-web`
    - In `dependencyManagement`, import the Spring Boot BOM and manage JUnit 5 (BOM), AssertJ, and jqwik versions; configure Surefire for the JUnit Platform so jqwik and JUnit 5 tests both run and `-DexcludedGroups=cobc` works
    - Create `seance-runtime/pom.xml` with no non-test dependencies, `seance-core/pom.xml` with test-scope dependencies on JUnit 5, AssertJ, jqwik, and `seance-runtime` (test scope), no Spring, and `seance-web/pom.xml` depending on `seance-core` plus Spring Boot starters
    - Leave `seance-runtime` and `seance-web` without production classes; ensure both build as placeholders
    - Add a test helper `CobcAvailability` in `seance-core/src/test/java/dev/seance/core/` that checks for `cobc` on `PATH` and calls `Assumptions.assumeTrue(...)` so `@Tag("cobc")` tests report as skipped
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 1.1, 1.2, 1.3, 1.4, 1.5, 1.6, 1.7, 1.8, 1.9_

  - [x] 1.2 Add `.gitignore` and `KIRO_NOTES.md`
    - `.gitignore` ignores `target/`, `.idea/`, `*.iml`, `.classpath`, `.project`, `.settings/`, `.vscode/`, `*.class`, `.DS_Store`, `Thumbs.db`; it contains no pattern that matches `.kiro/` or files beneath it
    - `KIRO_NOTES.md` contains the level-2 headings, in order: "Spec-driven development", "Steering", "Hooks", "Property-based testing: bugs caught", "MCP"
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 2.1, 2.2, 2.3_

  - [x] 1.3 Write build and housekeeping structure tests
    - `BuildStructureTest` in `seance-core` tests: parse the parent `pom.xml` (via `java.xml` DOM) and assert packaging `pom`, the three modules, release 21, managed JUnit 5, AssertJ, jqwik, and Spring Boot BOM entries; assert `seance-runtime/pom.xml` has no non-test dependencies and `seance-core/pom.xml` has no `org.springframework` dependency
    - Assert `.gitignore` contains the required patterns and that no line ignores `.kiro`; assert `KIRO_NOTES.md` headings appear in the required order
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 1.1, 1.2, 1.3, 1.4, 1.5, 1.6, 2.1, 2.2, 2.3_

- [x] 2. Exceptions and source normalization
  - [x] 2.1 Create the exception hierarchy
    - `SeanceException(String message, int line, int column)` (unchecked) with `line()`/`column()` accessors, plus an overload that also takes a `Throwable cause`; `ParseException` and `UnsupportedFeatureException` subtypes, all in `dev.seance.core`
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 19.1_

  - [x] 2.2 Implement `SourceNormalizer` and `NormalizedLine`
    - In `dev.seance.core.source`: split on `\r\n`, `\n`, `\r`; reject the first tab with `ParseException` at its line/column; drop columns 1–6 and everything past column 72; treat lines shorter than 7 chars as blank; exclude `*`, `/`, `D`, `d` comment lines; `-` → `UnsupportedFeatureException` naming continuation lines at column 7; any other non-space indicator → `ParseException` at column 7
    - `NormalizedLine(String code, int originalLineNumber)`; code offset `k` maps to column `8 + k`
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 4.1, 4.2, 4.3, 4.4, 4.5, 4.6, 4.7, 4.8, 4.9, 4.10_

  - [x] 2.3 Write `SourceNormalizerTest`
    - Cover each line-ending form, sequence-area and past-72 stripping, each comment indicator, short lines, continuation (line + column 7), bad indicator (line + column 7), first-tab position, and the offset → column mapping
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 4.1–4.10, 22.1, 22.3_

- [x] 3. Lexical analysis
  - [x] 3.1 Implement `TokenType`, `Token`, and `Lexer`
    - In `dev.seance.core.lexer`: word (letters/digits/hyphens, at least one letter, no leading/trailing hyphen, upper-cased), numeric literal (optional sign, digits, optional `.digits`; >18 digits → `UnsupportedFeatureException`), alphanumeric literal (`'` or `"`, case preserved, doubled delimiter → one; unterminated → `ParseException` at opening delimiter), operators with maximal munch (`**`, `>=`, `<=` first), period only before whitespace or end of line, unknown character → `ParseException` naming it; always end with one `EOF` token
    - Every token carries the original line and the column of its first character
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 5.1, 5.2, 5.3, 5.4, 5.5, 5.6, 5.7, 5.8, 5.9, 5.10, 5.11_

  - [x] 3.2 Write `LexerTest`
    - Cover every token type, positions on multi-line input, case normalization, `3.14` versus a sentence period, signed literals, doubled quotes, each operator, each error branch with exact line/column, and the 18-digit limit
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 5.1–5.11, 22.1, 22.3_

- [x] 4. PIC clause parsing
  - [x] 4.1 Implement `PicParser` and the `TypedPic` records
    - Create `TypedPic` (sealed), `NumericPic(intDigits, decDigits, signed)`, `AlphanumericPic(length)` in `dev.seance.core.ast`; `PicParser.parse(String pic, int line, int column)` in `dev.seance.core.parser`
    - Expand `9(n)`/`X(n)` mixed with single symbols, case-insensitive; error branches per design table: unknown symbol, misplaced/duplicate `S`, duplicate `V`, `X` mixed with `9`/`S`/`V`, >18 digits → `UnsupportedFeatureException` naming the symbol; zero count, unclosed paren, non-digit count, zero digit positions → `ParseException`; all at the PIC string's line/column
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 6.1, 6.2, 6.3, 6.4, 6.5, 6.6, 6.7, 6.8, 6.9_

  - [x] 4.2 Write `PicParserTest`
    - Cover `9(3)99V9(2)`, `S9(5)V99`, `x(10)`, single-symbol forms, and each error branch with exception type, named symbol, and position; include edited-PIC symbols `Z $ , . CR DB B 0 /` as unsupported
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 6.1–6.9, 22.1, 22.3_

- [x] 5. AST model
  - [x] 5.1 Create the AST records and sealed interfaces
    - In `dev.seance.core.ast`: `Program`, `DataItem`, `Paragraph`, `Value`/`NumericValue`/`StringValue`/`FigurativeValue`/`Figurative`, the `Statement` hierarchy (including `RoundTarget`, `Perform` with `PerformKind` variants), `Expression` (`NumberLiteral`, `Identifier`, `UnaryMinus`, `BinaryOp`, `BinOp`), `Condition` (`Relational`, `RelOp`, `SignCondition`, `Sign`, `Not`, `And`, `Or`), `Operand`, `DisplayOperand`, `StringLiteral`, `FigurativeOperand`, exactly as in the design
    - Use `BigDecimal` for numeric values; make lists immutable with `List.copyOf` in compact constructors; every `Statement` exposes `line()` and `statementText()`
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 7.1, 7.2, 7.3, 7.4, 7.5, 7.6, 7.7, 7.8, 7.9_

  - [x] 5.2 Implement `AstEquality`
    - `AstEquality.equal(Program a, Program b)` using pattern-matching `switch` over the sealed types; compare semantic fields only, ignoring `line` and `statementText`; compare `BigDecimal` values with `compareTo`-consistent rules matching how the parser builds literals
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 7.10_

  - [x] 5.3 Write `AstEqualityTest`
    - Equal trees compare equal; trees differing only in lines or statement text compare equal; trees differing in any semantic field (operator, operand, ROUNDED flag, PIC, value, branch contents, paragraph order) compare unequal
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 7.10, 22.1_

- [x] 6. Checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise. Confirm `mvn -q clean verify` passes.

- [x] 7. Parser: program headers and data division
  - [x] 7.1 Implement `Parser` scaffolding, `FrontEnd`, and the IDENTIFICATION/ENVIRONMENT divisions
    - `Parser` with a token cursor and helpers that throw `ParseException` naming the found token and the expected element; at EOF report the position just after the last token, or line 1/column 1 with no tokens
    - `FrontEnd.parse(String)` chains `SourceNormalizer` → `Lexer` → `Parser` (no exception boundary yet; added in 11.7)
    - Parse IDENTIFICATION DIVISION and PROGRAM-ID (optional period after PROGRAM-ID); skip AUTHOR, INSTALLATION, DATE-WRITTEN, DATE-COMPILED, SECURITY, REMARKS; ENVIRONMENT DIVISION with skipped CONFIGURATION SECTION; INPUT-OUTPUT SECTION → `UnsupportedFeatureException`
    - Parse the PROCEDURE DIVISION header (USING/RETURNING → `UnsupportedFeatureException` at the keyword) with an empty body; statement parsing follows in task 8
    - Reject COPY in any division with `UnsupportedFeatureException` at the COPY keyword
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 8.1, 8.2, 8.3, 8.4, 8.5, 10.10, 16.3, 19.4, 19.5, 19.6_

  - [x] 7.2 Write `ParserTest` cases for headers
    - PROGRAM-ID extraction; skipped ignorable paragraphs; missing IDENTIFICATION or PROGRAM-ID (position of first mismatching token); CONFIGURATION SECTION skipped; INPUT-OUTPUT SECTION, USING, RETURNING, and COPY with exact line/column; EOF errors naming the expected element
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 8.1–8.5, 10.10, 16.3, 19.4, 22.1, 22.3_

  - [x] 7.3 Implement DATA DIVISION / WORKING-STORAGE parsing
    - Parse entries into `DataItem`: levels 01, 05–49, 77 with or without leading zero; nest under nearest preceding lower level; PIC/PICTURE [IS] via `PicParser`; VALUE [IS] with numeric literal, alphanumeric literal, ZERO/ZEROS/ZEROES, SPACE/SPACES; USAGE DISPLAY or bare DISPLAY accepted
    - Rejections: non-WORKING-STORAGE section; level 66, 88, 77 under a group, OCCURS, REDEFINES, USAGE other than DISPLAY (COMP, COMP-3, BINARY, …), FILLER → `UnsupportedFeatureException` at the offending token; VALUE on a group → `UnsupportedFeatureException` at VALUE; level-77 or leaf item without PIC → `ParseException` at the level number; missing period → `ParseException` at the next token
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 9.1, 9.2, 9.3, 9.4, 9.5, 9.6, 9.7, 9.8, 9.9, 9.10, 9.11, 7.2, 7.3_

  - [x] 7.4 Write `ParserTest` cases for the data division
    - Nesting of 01/05/10 groups and level-77 items; each PIC and VALUE form; USAGE DISPLAY; one test per unsupported data construct with expected line and column; missing-PIC and missing-period errors
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 9.1–9.11, 22.1, 22.3_

- [x] 8. Parser: procedure division statements
  - [x] 8.1 Implement procedure structure, statement dispatch, and simple statements
    - Leading statements before the first paragraph; a word followed by a period at sentence start begins a `Paragraph`; statements belong to the current paragraph; `SECTION` header → `UnsupportedFeatureException` at the section name
    - Statement dispatch: EVALUATE, GO, ALTER, STRING, UNSTRING, INSPECT, CALL, COPY, OPEN, CLOSE, READ, WRITE, REWRITE, DELETE, START, SEARCH, SET, INITIALIZE, EXIT → `UnsupportedFeatureException` naming the verb; any other unknown word → `ParseException` naming it
    - Capture `line` and `Statement_Text` (tokens joined by single spaces; header-only for IF and inline PERFORM) for every statement
    - Implement DISPLAY (operands, `[WITH] NO ADVANCING`, UPON → unsupported), ACCEPT (FROM → unsupported), STOP RUN, GOBACK, CONTINUE
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 10.1, 10.2, 10.3, 10.9, 15.1, 15.2, 15.3, 15.4, 15.5, 15.6, 16.1, 16.2, 16.4, 16.5, 7.5_

  - [x] 8.2 Write `ParserTest` cases for structure and simple statements
    - Leading statements plus multiple paragraphs; Statement_Text across line breaks; each DISPLAY operand kind and NO ADVANCING form; ACCEPT; STOP RUN/GOBACK/CONTINUE; one test per unsupported verb, SECTION, DISPLAY UPON, ACCEPT FROM with expected line/column; unknown verb `ParseException`
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 10.1–10.3, 10.9, 15.1–15.6, 16.2, 16.4, 7.5, 22.3_

  - [x] 8.3 Implement MOVE and arithmetic statements
    - MOVE with multiple targets; ADD TO / ADD GIVING; SUBTRACT FROM / SUBTRACT GIVING; MULTIPLY BY / MULTIPLY GIVING; DIVIDE INTO / INTO GIVING / BY GIVING; per-target ROUNDED; sending operands accept identifiers or numeric literals, receiving and GIVING operands require identifiers
    - ON SIZE ERROR, NOT ON SIZE ERROR, REMAINDER → `UnsupportedFeatureException` at the phrase's first keyword; missing keyword/operand → `ParseException` at the first non-fitting token
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 11.1, 11.2, 11.3, 11.4, 11.5, 11.6, 11.7, 11.8, 11.9, 11.10, 11.11, 11.12, 11.13, 7.6_

  - [x] 8.4 Write `ParserTest` cases for MOVE and arithmetic
    - One test per variant asserting operand roles (for example `MULTIPLY A BY B` puts the result in B; `DIVIDE A BY B GIVING C` has dividend A), ROUNDED on only the operand it follows, literal sending operands, literal receiving operand rejected, and each unsupported phrase with line/column
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 11.1–11.13, 7.6, 22.3_

  - [x] 8.5 Implement COMPUTE and arithmetic expressions
    - One method per precedence level: `+ -` (left-assoc) < `* /` (left-assoc) < unary minus < `**` (right-assoc); parentheses; depth counter rejecting the opening parenthesis at depth 101 with `ParseException` (shared with conditions); FUNCTION → `UnsupportedFeatureException`; unbalanced parentheses, missing operand, missing operator → `ParseException`
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 12.1, 12.2, 12.3, 12.4, 12.5, 12.6, 12.7, 12.8, 7.7_

  - [x] 8.6 Write `ParserTest` cases for COMPUTE
    - Tree shape for `A + B * C`, `A - B - C`, `A ** B ** C`, `-A ** 2`, parenthesized forms; ROUNDED; depth 100 accepted and depth 101 rejected at the right column; FUNCTION; each malformed-expression branch
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 12.1–12.8, 22.3_

  - [x] 8.7 Implement conditions and IF with the open-block stack
    - Condition grammar: OR < AND < NOT; parenthesized sub-conditions (disambiguate from parenthesized expressions by lookahead); relational with symbolic and long forms, optional IS/NOT, mapped to the same `RelOp`; sign conditions POSITIVE/NEGATIVE/ZERO with negation; expressions on either side; abbreviated combined conditions → `UnsupportedFeatureException` at the incomplete operand
    - IF with optional THEN, ELSE attached to innermost open IF without ELSE, END-IF closes innermost IF, sentence period closes all open IFs; second ELSE or unmatched END-IF → `ParseException`
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 13.1, 13.2, 13.3, 13.4, 13.5, 13.6, 13.7, 13.8, 13.9, 10.4, 10.5, 10.8, 7.8, 7.9_

  - [x] 8.8 Write `ParserTest` cases for IF and conditions
    - Every relational form (symbolic and long, with IS/NOT) producing identical nodes to its symbolic equivalent; each sign condition and negation; precedence of NOT/AND/OR; nested IF closed by END-IF and by a period; dangling ELSE; abbreviated combined condition, two ELSEs, unmatched END-IF with line/column
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 13.1–13.9, 10.4, 10.5, 10.8, 7.9, 22.3_

  - [x] 8.9 Implement PERFORM
    - Out-of-line simple, TIMES, UNTIL, VARYING; inline TIMES, UNTIL, VARYING ending in END-PERFORM (push/pop an inline-PERFORM frame on the open-block stack); optional `WITH TEST BEFORE`; a period inside an open inline PERFORM → `ParseException` at the period; unmatched END-PERFORM → `ParseException`
    - Distinguish out-of-line from inline by lookahead (paragraph-name word versus operand followed by TIMES, or UNTIL/VARYING/WITH)
    - THRU, THROUGH, WITH TEST AFTER, VARYING … AFTER → `UnsupportedFeatureException` at the first keyword; other mismatches → `ParseException`
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 14.1, 14.2, 14.3, 14.4, 14.5, 14.6, 14.7, 14.8, 10.6, 10.7, 10.8_

  - [x] 8.10 Write `ParserTest` cases for PERFORM
    - Each of the seven forms; nested inline PERFORM inside IF and vice versa; WITH TEST BEFORE; period inside inline PERFORM; unmatched END-PERFORM; THRU, THROUGH, TEST AFTER, VARYING AFTER with line/column
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 14.1–14.8, 10.6, 10.7, 22.3_

- [x] 9. Checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise. Confirm `mvn -q clean verify` passes.

- [x] 10. Sample programs
  - [x] 10.1 Write the six sample programs
    - `samples/simple-interest`, `compound-interest`, `payroll`, `grade-calculator`, `savings-goal`, `tax-calculator`, each as `<name>.cbl` (fixed format, Supported_Subset only, inputs via ACCEPT with at least one numeric target) and `<name>.md` (title line plus one-line description)
    - Compound interest: power by PERFORM loop of repeated multiplication; payroll: overtime IF with ELSE; grade calculator: nested IFs and DISPLAY of an alphanumeric item; savings goal: PERFORM UNTIL; tax: ROUNDED
    - Together the samples cover every statement form, PERFORM variant, condition form, data item form, and VALUE form listed in Req 3.11 and 3.12; loops terminate and no divisor can be zero for any ACCEPT input that fits its PIC
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 3.1, 3.2, 3.3, 3.4, 3.5, 3.6, 3.7, 3.8, 3.9, 3.10, 3.11, 3.12, 3.13_

  - [x] 10.2 Write `SampleCoverageTest`
    - Parse every `samples/*.cbl` with `FrontEnd` and walk the ASTs; assert, with a named failure per missing item, that the suite contains every form in Req 3.11 (each arithmetic variant, each PERFORM variant out-of-line and inline, DISPLAY WITH NO ADVANCING, STOP RUN, GOBACK, CONTINUE, IF with END-IF, IF closed by a period, every relational operator form, AND, OR, NOT, parenthesized condition, each sign condition) and Req 3.12 (level 77, group with children, signed, decimal, alphanumeric, each VALUE form)
    - Where the AST cannot distinguish a form (END-IF versus period, long versus symbolic relational), check the sample source text as well
    - Assert each sample has a matching `.md` with a title and description, and that the six required sample names exist
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 3.1, 3.2, 3.3, 3.11, 3.12, 3.16_

  - [x] 10.3 Write `SampleCobcTest` tagged `cobc`
    - `@Tag("cobc")`; use `CobcAvailability` to skip when `cobc` is absent; compile each sample with `cobc -x` via `ProcessBuilder` (argument list, temp working directory, 5 s timeout) and assert exit code 0
    - Finish with `mvn -q clean verify` passing (or `mvn test -DexcludedGroups=cobc` if `cobc` is unavailable)
    - _Requirements: 3.15, 1.8, 1.9_

- [x] 11. Symbol table and semantic validation
  - [x] 11.1 Implement `SymbolTable`
    - In `dev.seance.core.semantic`: index all DataItems (recursively) and Paragraphs by upper-case name; detect duplicates among data items, among paragraphs, and across both, throwing `ParseException` naming the duplicate at the second declaration's position
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 17.1, 17.3_

  - [x] 11.2 Write `SymbolTableTest`
    - Lookup of nested items and paragraphs; each duplicate kind with expected line/column
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 17.1, 17.3, 22.1_

  - [x] 11.3 Implement `Validator` reference checks
    - `Validator.validate(Program)` walks statements, expressions, and conditions in source order: unknown data name → `ParseException`; group item used in MOVE, arithmetic, COMPUTE, DISPLAY, ACCEPT, PERFORM TIMES/VARYING, or a condition → `UnsupportedFeatureException`; unknown PERFORM paragraph → `ParseException`; PERFORM cycle (including self-PERFORM) → `UnsupportedFeatureException` naming recursive PERFORM and listing the cycle, at the PERFORM that closes it
    - Return the same `Program` instance on success
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 17.2, 17.4, 17.5, 17.6, 17.13_

  - [x] 11.4 Write `ValidatorTest` cases for reference checks
    - Unknown identifier in each statement kind; group misuse per context; unknown paragraph; self-recursion and a three-paragraph cycle with expected cycle listing and position; valid program returned unchanged (same instance)
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 17.2, 17.4, 17.5, 17.6, 17.13, 22.3_

  - [x] 11.5 Implement `Validator` type checks
    - `**` exponent must be a non-negative integer literal → else `UnsupportedFeatureException`; alphanumeric item or literal in arithmetic, COMPUTE, PERFORM TIMES count, or VARYING control/FROM/BY → `ParseException`; MOVE alphanumeric/literal/SPACES to numeric → `UnsupportedFeatureException`; MOVE signed, decimal, or signed/non-integer literal to alphanumeric → `UnsupportedFeatureException`; alphanumeric-versus-numeric relational comparison or sign test on alphanumeric → `UnsupportedFeatureException`; VALUE/PIC type mismatch → `ParseException` at the VALUE clause
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 17.7, 17.8, 17.9, 17.10, 17.11, 17.12, 17.13_

  - [x] 11.6 Write `ValidatorTest` cases for type checks
    - Each rejection branch with expected exception type and line/column; the allowed cases (unsigned integer item or literal MOVEd to alphanumeric, ZEROS to alphanumeric, alphanumeric-to-alphanumeric comparison) pass
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 17.7–17.12, 22.3_

  - [x] 11.7 Add the exception boundary to `FrontEnd` and `Validator`
    - Wrap `FrontEnd.parse` and `Validator.validate` so any non-`SeanceException` `RuntimeException` or `Error` is rethrown as `ParseException` at the current token position (else line 1/column 1) **with the original throwable set as the cause**; keep the unguarded logic reachable from tests (for example a package-private `parseUnguarded`/`validateUnguarded`) so the robustness property can detect internal bugs
    - Add tests: a forced internal failure is converted to `ParseException` with line ≥ 1 and the original cause attached; `SeanceException`s pass through unchanged
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 20.2, 19.1, 19.2, 19.3_

- [x] 12. Checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise. Confirm `mvn -q clean verify` passes.

- [x] 13. COBOL pretty printer
  - [x] 13.1 Implement `CobolPrinter` layout, divisions, and data items
    - In `dev.seance.core.print`: emit IDENTIFICATION DIVISION with PROGRAM-ID, DATA DIVISION/WORKING-STORAGE SECTION only when data items exist, and PROCEDURE DIVISION; every line has six spaces, a blank indicator, and code ending at or before column 72; wrap long statements across lines at token boundaries (never inside a literal, because continuation lines are unsupported)
    - Print data items with level, name, `PIC`, and `VALUE` in canonical form; upper-case keywords and identifiers; alphanumeric literals in original case with delimiters doubled
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 18.1, 18.2, 18.3_

  - [x] 13.2 Implement statement, expression, and condition printing
    - Print every statement form in canonical syntax, close every IF with END-IF and every inline PERFORM with END-PERFORM, and end each paragraph's statements with a period
    - Add parentheses wherever needed to preserve AST evaluation order (respecting left-associativity of `+ - * /`, right-associativity of `**`, and unary minus versus `**`; NOT/AND/OR precedence; parenthesized conditions versus parenthesized expressions)
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 18.4, 18.5_

  - [x] 13.3 Write `CobolPrinterTest`
    - Expected text for each statement form, data item form, literal with embedded quotes, nested IF/PERFORM terminators, parenthesization cases (`A - (B - C)`, `(A ** B) ** C`, `(-A) ** 2`, `NOT (A = 1 AND B = 2)`), line-length and column-layout assertions, and parsing the output of each case back with `FrontEnd` to an `AstEquality`-equal tree
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 18.1–18.5, 22.1_

- [x] 14. jqwik property tests
  - [x] 14.1 Write the shared generators
    - In `seance-core/src/test/java/dev/seance/core/gen/`: `ProgramArbitraries.arbitraryProgram()` producing validator-valid Programs covering every supported statement, expression, condition, data item, and VALUE form, with bounded depth, identifiers drawn from declared items with type-correct use, acyclic PERFORM graphs, and literals short enough to fit one printed line
    - `PicArbitraries.arbitraryPic()` returning the rendered PIC string plus the intended kind, digit counts, signed flag, and length (mixed single symbols and `(n)` repetition, random case)
    - `TextArbitraries.arbitraryText()` (random strings up to 50 KB, mutated printed programs, truncations) and text mutators (insert `*` comment lines, overwrite columns 1–6, append past column 72, re-case outside literal spans)
    - Add a generator sanity test asserting generated programs pass `Validator` and include each statement form across a sample of draws
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 22.2_

  - [x] 14.2 Write property test for PIC fidelity
    - **Property 6: PIC parsing fidelity** in `PicParserProperties`, `@Property(tries = 100)` or more, tagged `Feature: cobol-parser, Property 6`
    - If jqwik finds a counterexample: first add it as a plain `@Example` regression test, then fix the code, then add a one-line entry under "Property-based testing: bugs caught" in `KIRO_NOTES.md`
    - Finish with `mvn -q clean verify` passing
    - **Validates: Requirements 20.6, 6.1, 6.2, 6.3, 6.4, 22.2**

  - [x] 14.3 Write property test for parse-print round trip
    - **Property 1: Parse-print round trip** in `CobolPrinterProperties`: `AstEquality.equal(FrontEnd.parse(print(ast)), ast)`, at least 100 tries
    - On a counterexample: add an `@Example` regression test first, fix the code, add a one-line `KIRO_NOTES.md` entry under "Property-based testing: bugs caught"
    - Finish with `mvn -q clean verify` passing
    - **Validates: Requirements 18.6, 7.9, 7.10, 12.2, 12.3, 12.4, 22.2**

  - [x] 14.4 Write property test for print idempotence
    - **Property 2: Print idempotence** in `CobolPrinterProperties`: `print(parse(print(ast)))` equals `print(ast)` as text, at least 100 tries
    - On a counterexample: add an `@Example` regression test first, fix the code, add a one-line `KIRO_NOTES.md` entry
    - Finish with `mvn -q clean verify` passing
    - **Validates: Requirements 18.7, 22.2**

  - [x] 14.5 Write property test for validator acceptance
    - **Property 8: Validator accepts valid programs unchanged** in `ValidatorProperties`: `validate(p)` does not throw and returns a Program `AstEquality`-equal to (and the same instance as) the input, at least 100 tries
    - On a counterexample: add an `@Example` regression test first, fix the code, add a one-line `KIRO_NOTES.md` entry
    - Finish with `mvn -q clean verify` passing
    - **Validates: Requirements 17.13, 22.2**

  - [x] 14.6 Write property test for robustness
    - **Property 3: Robustness / totality** in `FrontEndProperties` over `arbitraryText()`, at least 100 tries: front end then validator either returns a Program or throws a `SeanceException` subtype with line ≥ 1, column ≥ 1, and a non-empty message
    - Guard against the exception boundary making the property vacuous: fail if any thrown `SeanceException` has a non-`SeanceException` cause anywhere in its cause chain, and additionally run the unguarded entry points (`parseUnguarded`/`validateUnguarded`) and fail on any non-`SeanceException` throwable, so NPEs, index errors, and `StackOverflowError` still fail the property
    - Enforce a per-case time budget of 2 seconds (for example `assertTimeoutPreemptively`) so hangs fail the property
    - On a counterexample: add an `@Example` regression test first, fix the code, add a one-line `KIRO_NOTES.md` entry
    - Finish with `mvn -q clean verify` passing
    - **Validates: Requirements 20.1, 20.2, 20.3, 19.1, 19.2, 19.3, 22.2**

  - [x] 14.7 Write property test for comment insensitivity
    - **Property 4: Comment insensitivity** in `FrontEndProperties`: insert `*` comment lines at arbitrary positions in `print(ast)`; the parsed Program is `AstEquality`-equal to the one parsed from the unmodified text, at least 100 tries
    - On a counterexample: add an `@Example` regression test first, fix the code, add a one-line `KIRO_NOTES.md` entry
    - Finish with `mvn -q clean verify` passing
    - **Validates: Requirements 20.4, 22.2**

  - [x] 14.8 Write property test for sequence-area and past-column-72 insensitivity
    - **Property 5: Sequence-area and past-column-72 insensitivity** in `FrontEndProperties`: overwrite columns 1–6 and/or append text after column 72 on arbitrary lines (padding short lines to column 72 first, and keeping tabs out of the noise); the parsed Program is `AstEquality`-equal to the original, at least 100 tries
    - On a counterexample: add an `@Example` regression test first, fix the code, add a one-line `KIRO_NOTES.md` entry
    - Finish with `mvn -q clean verify` passing
    - **Validates: Requirements 20.5, 22.2**

  - [x] 14.9 Write property test for case insensitivity
    - **Property 7: Case insensitivity** in `FrontEndProperties`: re-case letters outside alphanumeric literals in `print(ast)`; the parsed Program is `AstEquality`-equal to the original, at least 100 tries
    - On a counterexample: add an `@Example` regression test first, fix the code, add a one-line `KIRO_NOTES.md` entry
    - Finish with `mvn -q clean verify` passing
    - **Validates: Requirements 20.7, 22.2**

- [x] 15. Checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise. Confirm `mvn -q clean verify` passes.

- [x] 16. Integration, performance, and error-reporting tests
  - [x] 16.1 Write `SampleSuiteTest` (all samples parse and validate)
    - For every `.cbl` in `samples/`, run `FrontEnd` then `Validator` and assert a Program is returned with no exception; fail if fewer than six samples are found
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 3.4, 3.14, 22.4_

  - [x] 16.2 Write `FrontEndPerformanceTest`
    - Generate a valid 1,000-line program from the Supported_Subset (data items plus paragraphs using mixed statements); run `FrontEnd` + `Validator` 5 warm-up times then 10 measured times in the same JVM with `System.nanoTime`; assert the median is under 500 ms
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 21.1, 21.2_

  - [x] 16.3 Write `UnsupportedConstructsTest`
    - A parameterized table with one minimal program per Unsupported_Construct named in Requirements 8–17 (and the `cobol-semantics.md` list), asserting `UnsupportedFeatureException`, a message naming the construct, and the expected line and column of the construct's first token
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 16.1, 16.5, 22.3, 19.5_

  - [x] 16.4 Write `FrontEndTest` for error reporting
    - Two errors in one program → the first in source order is reported; truncated source → `ParseException` naming the expected element at the position just after the last token; empty source → line 1, column 1; unexpected-token messages include the token text and the expected element; all reported lines and columns are ≥ 1
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 19.1, 19.2, 19.3, 19.4, 19.5, 19.6_

- [x] 17. Final checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise. Confirm `mvn -q clean verify` passes and `mvn test -DexcludedGroups=cobc` runs every non-`cobc` test.

- [x] 18. Record the spec summary in `KIRO_NOTES.md`
  - Add a short entry under "Spec-driven development" summarizing how the `cobol-parser` spec was structured (requirements-first, 22 requirements, design with EBNF and eight correctness properties, task order from skeleton through property tests)
  - Finish with `mvn -q clean verify` passing
  - _Requirements: 2.4_

## Notes

- No task is optional. Every test and property-test task is required.
- Every task ends with `mvn -q clean verify` passing (or `mvn test -DexcludedGroups=cobc` when `cobc` is unavailable locally).
- Property tests use jqwik with at least 100 tries and carry a `Feature: cobol-parser, Property N` tag comment. When a property finds a counterexample, first add a plain `@Example` regression test, then fix the code, then add a one-line entry under "Property-based testing: bugs caught" in `KIRO_NOTES.md`.
- The robustness property (14.6) checks cause chains and the unguarded entry points so the exception boundary from 11.7 cannot hide internal bugs.
- `ParserTest` grows across tasks 7.2–8.10; `FrontEndProperties` and `CobolPrinterProperties` grow across several property tasks. The dependency graph places tasks that edit the same file in separate waves.

## Task Dependency Graph

```json
{
  "waves": [
    { "id": 0, "tasks": ["1.1", "1.2"] },
    { "id": 1, "tasks": ["1.3"] },
    { "id": 2, "tasks": ["2.1"] },
    { "id": 3, "tasks": ["2.2"] },
    { "id": 4, "tasks": ["2.3"] },
    { "id": 5, "tasks": ["3.1"] },
    { "id": 6, "tasks": ["3.2"] },
    { "id": 7, "tasks": ["4.1"] },
    { "id": 8, "tasks": ["4.2", "5.1"] },
    { "id": 9, "tasks": ["5.2"] },
    { "id": 10, "tasks": ["5.3"] },
    { "id": 11, "tasks": ["6"] },
    { "id": 12, "tasks": ["7.1"] },
    { "id": 13, "tasks": ["7.2"] },
    { "id": 14, "tasks": ["7.3"] },
    { "id": 15, "tasks": ["7.4"] },
    { "id": 16, "tasks": ["8.1"] },
    { "id": 17, "tasks": ["8.2"] },
    { "id": 18, "tasks": ["8.3"] },
    { "id": 19, "tasks": ["8.4"] },
    { "id": 20, "tasks": ["8.5"] },
    { "id": 21, "tasks": ["8.6"] },
    { "id": 22, "tasks": ["8.7"] },
    { "id": 23, "tasks": ["8.8"] },
    { "id": 24, "tasks": ["8.9"] },
    { "id": 25, "tasks": ["8.10"] },
    { "id": 26, "tasks": ["9"] },
    { "id": 27, "tasks": ["10.1", "11.1"] },
    { "id": 28, "tasks": ["10.2", "10.3", "11.2"] },
    { "id": 29, "tasks": ["11.3"] },
    { "id": 30, "tasks": ["11.4"] },
    { "id": 31, "tasks": ["11.5"] },
    { "id": 32, "tasks": ["11.6"] },
    { "id": 33, "tasks": ["11.7"] },
    { "id": 34, "tasks": ["12"] },
    { "id": 35, "tasks": ["13.1"] },
    { "id": 36, "tasks": ["13.2"] },
    { "id": 37, "tasks": ["13.3"] },
    { "id": 38, "tasks": ["14.1"] },
    { "id": 39, "tasks": ["14.2", "14.3", "14.5", "14.6"] },
    { "id": 40, "tasks": ["14.4", "14.7"] },
    { "id": 41, "tasks": ["14.8"] },
    { "id": 42, "tasks": ["14.9"] },
    { "id": 43, "tasks": ["15"] },
    { "id": 44, "tasks": ["16.1", "16.2", "16.3", "16.4"] },
    { "id": 45, "tasks": ["17"] },
    { "id": 46, "tasks": ["18"] }
  ]
}
```
