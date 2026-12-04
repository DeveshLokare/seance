# Requirements Document

## Introduction

This spec covers the front end of Séance: the Maven project skeleton, the bundled sample COBOL programs, and the `seance-core` packages that turn fixed-format COBOL source text into a validated abstract syntax tree (AST). The packages in scope are `dev.seance.core.source`, `dev.seance.core.lexer`, `dev.seance.core.ast`, `dev.seance.core.parser`, and `dev.seance.core.semantic`, plus a `CobolPrinter` that prints an AST back to normalized COBOL text.

The steering documents in `.kiro/steerling/` (`cobol-semantics.md`, `product.md`, `structure.md`, `tech.md`) are binding. The Supported_Subset, the fixed source format rules, and the exception types are defined there and this spec does not extend them. Where this document and `cobol-semantics.md` disagree, `cobol-semantics.md` wins, and GnuCOBOL wins over both.

Out of scope: Java translation, the runtime classes (`CobolNumeric`, `CobolAlphanumeric`, `CobolIO`, `StopRun`), equivalence verification, explanations, and the web application. Those belong to the `java-translator`, `equivalence-checker`, and `web-app` specs.

## Glossary

- **Seance_Build**: The Maven multi-module build rooted at the repository's parent `pom.xml`, consisting of the modules `seance-runtime`, `seance-core`, and `seance-web`.
- **Repository**: The Séance Git working tree rooted at the directory containing the parent `pom.xml`.
- **Supported_Subset**: The COBOL divisions, data item forms, PIC symbols, statements, and conditions listed under "Supported subset (v1)" in `cobol-semantics.md`.
- **Unsupported_Construct**: Any COBOL construct outside the Supported_Subset, including every construct listed under "Everything else → UnsupportedFeatureException" in `cobol-semantics.md`.
- **SeanceException**: The base exception type with constructor `SeanceException(String message, int line, int column)` defined in `tech.md`.
- **ParseException**: The SeanceException subtype for malformed source code and semantic errors that are not Unsupported_Constructs.
- **UnsupportedFeatureException**: The SeanceException subtype for source code that uses an Unsupported_Construct.
- **Original_Line_Number**: The 1-based line number of a line in the source text exactly as submitted, counting every line including comment and blank lines.
- **Original_Column**: The 1-based column of a character within its source line exactly as submitted, where column 7 is the Indicator_Area and column 8 is the first column of the Code_Area.
- **Sequence_Area**: Columns 1 through 6 of a fixed-format source line.
- **Indicator_Area**: Column 7 of a fixed-format source line.
- **Code_Area**: Columns 8 through 72 of a fixed-format source line.
- **Comment_Line**: A source line whose Indicator_Area contains `*`, `/`, or `D` (or `d`).
- **Source_Normalizer**: The component in `dev.seance.core.source` that converts raw fixed-format source text into Normalized_Lines.
- **Normalized_Line**: The Code_Area text of one non-comment source line, paired with that line's Original_Line_Number.
- **Lexer**: The component in `dev.seance.core.lexer` that converts Normalized_Lines into a sequence of Tokens.
- **Token**: A lexical unit (word, numeric literal, alphanumeric literal, operator, or period) carrying its type, text, Original_Line_Number, and Original_Column.
- **Pic_Parser**: The component that converts a PIC character string into a Typed_Pic.
- **Typed_Pic**: Either a numeric PIC (integer digit count, decimal digit count, signed flag) or an alphanumeric PIC (length).
- **AST**: The immutable tree of records and sealed interfaces in `dev.seance.core.ast` representing a parsed program, rooted at a Program node.
- **Parser**: The recursive-descent component in `dev.seance.core.parser` that converts Tokens into an AST.
- **Front_End**: The single entry point that runs the Source_Normalizer, the Lexer, and the Parser in sequence on raw source text and returns a Program node.
- **Symbol_Table**: The component in `dev.seance.core.semantic` that indexes the data items and paragraphs of a Program by name.
- **Validator**: The component in `dev.seance.core.semantic` that checks a Program against the semantic rules of the Supported_Subset.
- **Cobol_Printer**: The component that prints an AST as fixed-format COBOL source text.
- **Elementary_Item**: A data item declared with a PIC clause.
- **Group_Item**: A data item declared without a PIC clause, which only contains subordinate data items.
- **Statement_Text**: The source text of a statement from its first Token through its last Token, with each run of whitespace (including line breaks) collapsed to one space. For IF statements and inline PERFORM statements, Statement_Text covers only the header up to, and excluding, the first nested statement.
- **Sentence**: A sequence of statements in the PROCEDURE DIVISION terminated by a period.
- **Sample_Program**: A bundled COBOL program in the `samples/` directory, consisting of a `<name>.cbl` source file and a `<name>.md` description file.
- **Sample_Suite**: The set of all Sample_Programs in the `samples/` directory.
- **Cobc**: The GnuCOBOL 3.x compiler invoked as `cobc -x` with the default dialect and fixed source format.

## Requirements

### Requirement 1: Maven multi-module skeleton

**User Story:** As a developer, I want a Maven multi-module build with shared dependency management, so that every module builds and tests with one command.

#### Acceptance Criteria

1. THE Seance_Build SHALL consist of a parent `pom.xml` with packaging `pom` that declares the modules `seance-runtime`, `seance-core`, and `seance-web`.
2. THE Seance_Build SHALL compile every module with Java release 21.
3. THE parent `pom.xml` SHALL manage the versions of JUnit 5, AssertJ, jqwik, and the Spring Boot dependencies (through the Spring Boot BOM) in its `dependencyManagement` section.
4. THE `seance-runtime` module SHALL declare zero dependencies outside test scope.
5. THE `seance-core` module SHALL declare zero Spring dependencies.
6. THE Seance_Build SHALL follow the dependency direction `seance-web` → `seance-core` → `seance-runtime` (test scope only) defined in `structure.md`.
7. WHEN `mvn -q clean verify` is run in the Repository root on a machine with Java 21 and Maven, THE Seance_Build SHALL complete with exit code 0, including while the `seance-runtime` and `seance-web` modules contain no production classes.
8. WHEN `mvn test -DexcludedGroups=cobc` is run in the Repository root, THE Seance_Build SHALL run every JUnit 5 and jqwik test except those tagged `cobc`.
9. IF Cobc is not on the `PATH`, THEN THE Seance_Build SHALL skip every test tagged `cobc` through a JUnit assumption and report those tests as skipped.

### Requirement 2: Repository housekeeping files

**User Story:** As a developer, I want standard ignore rules and a notes file, so that build output stays out of version control and Kiro usage is recorded for the submission.

#### Acceptance Criteria

1. THE Repository SHALL contain a `.gitignore` file that ignores Maven build output (`target/`), IDE metadata for IntelliJ IDEA, Eclipse, and VS Code, compiled class files, and operating-system metadata files.
2. THE `.gitignore` file SHALL leave the `.kiro/` directory and every file beneath the `.kiro/` directory tracked by Git.
3. THE Repository SHALL contain a `KIRO_NOTES.md` file with the level-2 headings "Spec-driven development", "Steering", "Hooks", "Property-based testing: bugs caught", and "MCP", in that order.
4. WHEN the final implementation task of this spec is completed, THE `KIRO_NOTES.md` file SHALL contain an entry under "Spec-driven development" summarizing how the `cobol-parser` spec was structured.

### Requirement 3: Sample programs

**User Story:** As a hackathon judge, I want realistic banking and business sample programs, so that I can see Séance work on recognizable COBOL without writing any.

#### Acceptance Criteria

1. THE Sample_Suite SHALL contain six Sample_Programs: a simple interest calculator, a compound interest calculator, a payroll calculator with overtime, a grade calculator, a savings goal calculator, and a tax calculator.
2. THE Sample_Suite SHALL name each Sample_Program's files in kebab-case as `<name>.cbl` and `<name>.md` with the same `<name>`.
3. THE `<name>.md` file of each Sample_Program SHALL contain a title line and a one-line description.
4. THE `<name>.cbl` file of each Sample_Program SHALL use fixed source format and only constructs from the Supported_Subset.
5. THE `<name>.cbl` file of each Sample_Program SHALL read the program's inputs with ACCEPT, with at least one ACCEPT whose target is a numeric Elementary_Item.
6. THE compound interest Sample_Program SHALL compute powers with a PERFORM loop of repeated multiplication.
7. THE payroll Sample_Program SHALL compute overtime pay with an IF statement that has an ELSE branch.
8. THE grade calculator Sample_Program SHALL use nested IF statements and DISPLAY an alphanumeric Elementary_Item.
9. THE savings goal Sample_Program SHALL use a PERFORM UNTIL loop.
10. THE tax Sample_Program SHALL use the ROUNDED phrase on at least one arithmetic statement.
11. THE Sample_Suite SHALL, taken together, contain at least one instance of every statement form and every condition form listed in the Supported_Subset, including each arithmetic statement variant, each PERFORM variant (out-of-line and inline), `DISPLAY ... WITH NO ADVANCING`, `STOP RUN`, `GOBACK`, `CONTINUE`, IF terminated by `END-IF`, IF terminated by a period, every relational operator form, `AND`, `OR`, `NOT`, parenthesized conditions, and each sign condition.
12. THE Sample_Suite SHALL, taken together, declare at least one level-77 item, at least one Group_Item with subordinate Elementary_Items, a signed numeric item, a numeric item with decimal digits, an alphanumeric item, and VALUE clauses of each supported form (numeric literal, alphanumeric literal, ZERO/ZEROS/ZEROES, SPACE/SPACES).
13. FOR every ACCEPT input text that fits the PIC of the ACCEPT target, THE Sample_Programs SHALL terminate after a finite number of loop iterations and SHALL avoid division by a zero divisor.
14. WHEN the Front_End and the Validator process the `<name>.cbl` file of any Sample_Program, THE Validator SHALL report zero errors.
15. WHERE Cobc is on the `PATH`, WHEN Cobc compiles the `<name>.cbl` file of any Sample_Program, THE Cobc compilation SHALL complete with exit code 0.
16. THE test suite SHALL include an automated coverage test that fails when the Sample_Suite lacks an instance of any statement form or condition form required by criterion 11.

### Requirement 4: Fixed-format source normalization

**User Story:** As a developer, I want fixed-format source normalized into code-area lines with their original line numbers, so that later stages ignore column conventions and still report accurate locations.

#### Acceptance Criteria

1. WHEN the Source_Normalizer receives source text, THE Source_Normalizer SHALL split the text into lines on `\r\n`, `\n`, or `\r`.
2. THE Source_Normalizer SHALL discard the Sequence_Area of every line.
3. THE Source_Normalizer SHALL discard every character after column 72 of every line.
4. WHEN a line has a Comment_Line indicator (`*`, `/`, `D`, or `d`) in the Indicator_Area, THE Source_Normalizer SHALL exclude the line from the Normalized_Lines.
5. WHEN a line is shorter than 7 characters, THE Source_Normalizer SHALL treat the line as blank.
6. IF a line has `-` in the Indicator_Area, THEN THE Source_Normalizer SHALL throw an UnsupportedFeatureException naming continuation lines, with the line's Original_Line_Number and column 7.
7. IF a line has a character other than space, `*`, `/`, `D`, `d`, or `-` in the Indicator_Area, THEN THE Source_Normalizer SHALL throw a ParseException with the line's Original_Line_Number and column 7.
8. THE Source_Normalizer SHALL pair each Normalized_Line with the Original_Line_Number of the source line the Normalized_Line came from.
9. THE Source_Normalizer SHALL preserve the Original_Column of every Code_Area character so that a Normalized_Line character at Code_Area offset `k` (0-based) maps to Original_Column `8 + k`.
10. IF the source text contains a tab character, THEN THE Source_Normalizer SHALL throw a ParseException with the Original_Line_Number and Original_Column of the first tab character.

### Requirement 5: Lexical analysis

**User Story:** As a developer, I want the source split into positioned tokens, so that the Parser works on clean input and every error points to an exact location.

#### Acceptance Criteria

1. WHEN the Lexer receives Normalized_Lines, THE Lexer SHALL produce Tokens of the types word, numeric literal, alphanumeric literal, operator, and period, followed by one end-of-input Token.
2. THE Lexer SHALL attach to every Token the Original_Line_Number and the Original_Column of the Token's first character.
3. THE Lexer SHALL recognize a word as a sequence of letters, digits, and hyphens that contains at least one letter and neither starts nor ends with a hyphen.
4. THE Lexer SHALL normalize the text of every word Token to upper case.
5. THE Lexer SHALL recognize a numeric literal as an optional leading `+` or `-`, one or more digits, and an optional decimal point followed by one or more digits.
6. THE Lexer SHALL recognize an alphanumeric literal delimited by matching single quotes or matching double quotes, preserving the case of the literal content, and SHALL treat two consecutive delimiter characters inside the literal as one delimiter character.
7. THE Lexer SHALL recognize the operators `+`, `-`, `*`, `/`, `**`, `(`, `)`, `=`, `>`, `<`, `>=`, and `<=`.
8. THE Lexer SHALL recognize a period as a separator Token when the period is followed by whitespace or the end of a Normalized_Line.
9. IF an alphanumeric literal is not closed before the end of its Normalized_Line, THEN THE Lexer SHALL throw a ParseException with the Original_Line_Number and Original_Column of the opening delimiter.
10. IF the Lexer encounters a character that begins no recognized Token, THEN THE Lexer SHALL throw a ParseException that names the character, with the character's Original_Line_Number and Original_Column.
11. IF a numeric literal contains more than 18 digits, THEN THE Lexer SHALL throw an UnsupportedFeatureException with the literal's Original_Line_Number and Original_Column.

### Requirement 6: PIC clause parsing

**User Story:** As a developer, I want PIC strings converted into typed PIC descriptions, so that later stages know each field's digits, scale, sign, and length.

#### Acceptance Criteria

1. WHEN the Pic_Parser receives a PIC string consisting of an optional leading `S`, one or more `9` symbols, and at most one `V`, THE Pic_Parser SHALL return a numeric Typed_Pic whose integer digit count equals the number of `9` positions before the `V`, whose decimal digit count equals the number of `9` positions after the `V`, and whose signed flag is true exactly when the PIC string starts with `S`.
2. WHEN the Pic_Parser receives a PIC string consisting of one or more `X` symbols, THE Pic_Parser SHALL return an alphanumeric Typed_Pic whose length equals the number of `X` positions.
3. THE Pic_Parser SHALL expand the repetition forms `9(n)` and `X(n)` into `n` positions of the repeated symbol, and SHALL accept repetition and single symbols mixed in one PIC string (for example `9(3)99V9(2)`).
4. THE Pic_Parser SHALL treat PIC symbols case-insensitively.
5. IF a PIC string contains a symbol other than `9`, `S`, `V`, `X`, or a repetition count in parentheses, THEN THE Pic_Parser SHALL throw an UnsupportedFeatureException that names the symbol, with the Original_Line_Number and Original_Column of the PIC string.
6. IF a PIC string contains `S` at any position other than the first, more than one `S`, or more than one `V`, THEN THE Pic_Parser SHALL throw an UnsupportedFeatureException that names the misplaced symbol, with the Original_Line_Number and Original_Column of the PIC string.
7. IF a PIC string combines `X` with `9`, `S`, or `V`, THEN THE Pic_Parser SHALL throw an UnsupportedFeatureException with the Original_Line_Number and Original_Column of the PIC string.
8. IF a numeric PIC string has a total digit count (integer plus decimal) greater than 18, THEN THE Pic_Parser SHALL throw an UnsupportedFeatureException with the Original_Line_Number and Original_Column of the PIC string.
9. IF a PIC string has a repetition count of zero, an unclosed parenthesis, a non-digit repetition count, or zero digit positions in a numeric PIC, THEN THE Pic_Parser SHALL throw a ParseException with the Original_Line_Number and Original_Column of the PIC string.

### Requirement 7: AST model

**User Story:** As a developer of the translator, I want an immutable, typed AST that keeps source locations and statement text, so that the translator can emit Java with comments pointing back to the COBOL.

#### Acceptance Criteria

1. THE AST SHALL model Program, DataItem, Paragraph, Statement, Expression, and Condition as Java records and sealed interfaces, with no mutable fields.
2. THE AST Program node SHALL contain the PROGRAM-ID, the WORKING-STORAGE data items in source order, the statements that precede the first paragraph, and the Paragraphs in source order.
3. THE AST DataItem node SHALL contain the level number, the upper-case name, the Typed_Pic (absent for a Group_Item), the VALUE (absent when no VALUE clause is present), the subordinate DataItems in source order, and the Original_Line_Number.
4. THE AST SHALL define one Statement record type for each statement form in the Supported_Subset: MOVE, ADD (TO and GIVING), SUBTRACT (FROM and GIVING), MULTIPLY (BY and GIVING), DIVIDE (INTO, INTO GIVING, BY GIVING), COMPUTE, IF, PERFORM (out-of-line simple, TIMES, UNTIL, VARYING, and inline TIMES, UNTIL, VARYING), DISPLAY, ACCEPT, STOP RUN, GOBACK, and CONTINUE.
5. THE AST SHALL record, on every Statement node, the Original_Line_Number of the statement's first Token and the Statement_Text.
6. THE AST SHALL record, on every receiving operand of an arithmetic statement, whether the ROUNDED phrase follows that operand.
7. THE AST SHALL model Expressions as numeric literals, identifier references, unary minus, and binary operations for `+`, `-`, `*`, `/`, and `**`, with operator precedence and parenthesization reflected in the tree structure.
8. THE AST SHALL model Conditions as relational conditions (with operator `=`, `>`, `<`, `>=`, `<=`, or not-equal), sign conditions (POSITIVE, NEGATIVE, or ZERO, with a negation flag), NOT, AND, and OR.
9. THE AST SHALL represent the long relational forms (`EQUAL [TO]`, `GREATER [THAN]`, `LESS [THAN]`, with optional `IS` and `NOT`) with the same Condition nodes as the equivalent symbolic forms.
10. THE AST SHALL provide a structural equality check that compares two ASTs while ignoring Original_Line_Numbers, Original_Columns, and Statement_Text.

### Requirement 8: Identification and Environment divisions

**User Story:** As a developer, I want the Parser to read program headers per the Supported_Subset, so that typical program headers parse without manual cleanup.

#### Acceptance Criteria

1. WHEN the Parser reads an IDENTIFICATION DIVISION containing a PROGRAM-ID paragraph, THE Parser SHALL record the PROGRAM-ID name in the Program node.
2. WHEN the IDENTIFICATION DIVISION contains the paragraphs AUTHOR, INSTALLATION, DATE-WRITTEN, DATE-COMPILED, SECURITY, or REMARKS, THE Parser SHALL skip the contents of those paragraphs up to the next division header or recognized paragraph header.
3. IF the IDENTIFICATION DIVISION or the PROGRAM-ID paragraph is missing, THEN THE Parser SHALL throw a ParseException with the Original_Line_Number and Original_Column of the first Token that does not match the expected header.
4. WHEN the source contains an ENVIRONMENT DIVISION with a CONFIGURATION SECTION, THE Parser SHALL skip the contents of the CONFIGURATION SECTION.
5. IF the ENVIRONMENT DIVISION contains an INPUT-OUTPUT SECTION, THEN THE Parser SHALL throw an UnsupportedFeatureException naming INPUT-OUTPUT SECTION, with the Original_Line_Number and Original_Column of the section header.

### Requirement 9: Data Division parsing

**User Story:** As a developer, I want WORKING-STORAGE declarations parsed into a data item tree, so that the Validator and translator know every field's type and initial value.

#### Acceptance Criteria

1. WHEN the DATA DIVISION contains a WORKING-STORAGE SECTION, THE Parser SHALL parse each data description entry into a DataItem node.
2. THE Parser SHALL accept level numbers 01, 05 through 49, and 77, written with or without a leading zero.
3. THE Parser SHALL nest each DataItem under the nearest preceding DataItem with a lower level number, starting a new top-level item at each level 01 or 77 entry.
4. WHEN a data description entry contains a PIC or PICTURE clause, with or without the word IS, THE Parser SHALL convert the clause with the Pic_Parser.
5. WHEN a data description entry contains a VALUE clause, with or without the word IS, THE Parser SHALL record a numeric literal, an alphanumeric literal, ZERO, ZEROS, ZEROES, SPACE, or SPACES as the VALUE.
6. WHEN a data description entry contains a USAGE DISPLAY clause or a bare DISPLAY usage, THE Parser SHALL accept the entry as default usage.
7. IF the DATA DIVISION contains a section other than WORKING-STORAGE SECTION, THEN THE Parser SHALL throw an UnsupportedFeatureException naming the section, with the Original_Line_Number and Original_Column of the section header.
8. IF a data description entry uses level 66, level 77 under a group, level 88, OCCURS, REDEFINES, USAGE other than DISPLAY (including COMP, COMP-3, and BINARY), or FILLER, THEN THE Parser SHALL throw an UnsupportedFeatureException naming the construct, with the Original_Line_Number and Original_Column of the offending Token.
9. IF a level-77 item or an item without subordinate items has no PIC clause, THEN THE Parser SHALL throw a ParseException with the Original_Line_Number and Original_Column of the item's level number.
10. IF a Group_Item has a VALUE clause, THEN THE Parser SHALL throw an UnsupportedFeatureException naming VALUE on a group item, with the Original_Line_Number and Original_Column of the VALUE keyword.
11. IF a data description entry is not terminated by a period, THEN THE Parser SHALL throw a ParseException with the Original_Line_Number and Original_Column of the first Token after the entry.

### Requirement 10: Procedure Division structure

**User Story:** As a developer, I want paragraphs, sentences, and scope terminators parsed per COBOL rules, so that control flow in the AST matches the original program.

#### Acceptance Criteria

1. WHEN the Parser reads the PROCEDURE DIVISION, THE Parser SHALL collect the statements that precede the first paragraph header into the Program node's leading statements.
2. WHEN the Parser reads a word followed by a period at the start of a sentence position, THE Parser SHALL start a new Paragraph with that word as the paragraph name.
3. THE Parser SHALL assign every statement that follows a paragraph header, up to the next paragraph header or the end of the source, to that Paragraph.
4. WHEN a period ends a Sentence, THE Parser SHALL close every IF statement still open in that Sentence.
5. WHEN the Parser reads END-IF, THE Parser SHALL close the innermost open IF statement.
6. WHEN the Parser reads END-PERFORM, THE Parser SHALL close the innermost open inline PERFORM statement.
7. IF a period occurs inside an inline PERFORM before the matching END-PERFORM, THEN THE Parser SHALL throw a ParseException with the Original_Line_Number and Original_Column of the period.
8. IF END-IF or END-PERFORM occurs with no matching open statement, THEN THE Parser SHALL throw a ParseException with the Original_Line_Number and Original_Column of the terminator.
9. IF the PROCEDURE DIVISION contains a SECTION header, THEN THE Parser SHALL throw an UnsupportedFeatureException naming SECTION, with the Original_Line_Number and Original_Column of the section name.
10. IF the PROCEDURE DIVISION header has a USING or RETURNING phrase, THEN THE Parser SHALL throw an UnsupportedFeatureException naming the phrase, with the Original_Line_Number and Original_Column of the phrase keyword.

### Requirement 11: MOVE and arithmetic statements

**User Story:** As a developer, I want MOVE and every arithmetic statement variant parsed with correct operand roles, so that the translator can reproduce COBOL arithmetic exactly.

#### Acceptance Criteria

1. WHEN the Parser reads `MOVE src TO dst1 [dst2 ...]`, THE Parser SHALL create a MOVE Statement with the source operand and every receiving identifier in source order.
2. WHEN the Parser reads `ADD a [b ...] TO c [ROUNDED] [d [ROUNDED] ...]`, THE Parser SHALL create an ADD TO Statement with the addends and the receiving identifiers.
3. WHEN the Parser reads `ADD a b ... GIVING c [ROUNDED]`, THE Parser SHALL create an ADD GIVING Statement with the addends and the GIVING identifier.
4. WHEN the Parser reads `SUBTRACT a [b ...] FROM c [ROUNDED]`, THE Parser SHALL create a SUBTRACT FROM Statement with the subtrahends and the receiving identifier.
5. WHEN the Parser reads `SUBTRACT a ... FROM b GIVING c [ROUNDED]`, THE Parser SHALL create a SUBTRACT GIVING Statement with the subtrahends, the minuend `b`, and the GIVING identifier `c`.
6. WHEN the Parser reads `MULTIPLY a BY b [ROUNDED]`, THE Parser SHALL create a MULTIPLY BY Statement with multiplier `a` and receiving identifier `b`.
7. WHEN the Parser reads `MULTIPLY a BY b GIVING c [ROUNDED]`, THE Parser SHALL create a MULTIPLY GIVING Statement with operands `a` and `b` and GIVING identifier `c`.
8. WHEN the Parser reads `DIVIDE a INTO b [ROUNDED]`, THE Parser SHALL create a DIVIDE INTO Statement with divisor `a` and receiving identifier `b`.
9. WHEN the Parser reads `DIVIDE a INTO b GIVING c [ROUNDED]`, THE Parser SHALL create a DIVIDE INTO GIVING Statement with divisor `a`, dividend `b`, and GIVING identifier `c`.
10. WHEN the Parser reads `DIVIDE a BY b GIVING c [ROUNDED]`, THE Parser SHALL create a DIVIDE BY GIVING Statement with dividend `a`, divisor `b`, and GIVING identifier `c`.
11. THE Parser SHALL accept a numeric literal or an identifier for every sending operand of an arithmetic statement and SHALL require an identifier for every receiving or GIVING operand.
12. IF an arithmetic statement contains ON SIZE ERROR, NOT ON SIZE ERROR, or REMAINDER, THEN THE Parser SHALL throw an UnsupportedFeatureException naming the phrase, with the Original_Line_Number and Original_Column of the phrase's first keyword.
13. IF a MOVE or arithmetic statement is missing a required keyword or operand, THEN THE Parser SHALL throw a ParseException with the Original_Line_Number and Original_Column of the first Token that does not fit the statement form.

### Requirement 12: COMPUTE and arithmetic expressions

**User Story:** As a developer, I want COMPUTE expressions parsed with correct precedence, so that the translated arithmetic matches GnuCOBOL.

#### Acceptance Criteria

1. WHEN the Parser reads `COMPUTE x [ROUNDED] = expr`, THE Parser SHALL create a COMPUTE Statement with the receiving identifier, the ROUNDED flag, and the parsed Expression.
2. THE Parser SHALL give `**` higher precedence than unary minus, unary minus higher precedence than `*` and `/`, and `*` and `/` higher precedence than binary `+` and `-`.
3. THE Parser SHALL associate `+`, `-`, `*`, and `/` from left to right.
4. THE Parser SHALL associate `**` from right to left.
5. WHEN an Expression contains parentheses, THE Parser SHALL parse the parenthesized sub-expression as a single operand.
6. IF an Expression has unbalanced parentheses, a missing operand, or a missing operator, THEN THE Parser SHALL throw a ParseException with the Original_Line_Number and Original_Column of the first Token that does not fit the Expression grammar.
7. IF an Expression or Condition nests parentheses more than 100 levels deep, THEN THE Parser SHALL throw a ParseException with the Original_Line_Number and Original_Column of the opening parenthesis at depth 101.
8. IF an Expression contains the word FUNCTION, THEN THE Parser SHALL throw an UnsupportedFeatureException naming FUNCTION, with the Original_Line_Number and Original_Column of the FUNCTION keyword.

### Requirement 13: IF statements and conditions

**User Story:** As a developer, I want IF statements and every supported condition form parsed, so that branching logic is preserved.

#### Acceptance Criteria

1. WHEN the Parser reads `IF cond [THEN] statements [ELSE statements]` terminated by END-IF or by a period, THE Parser SHALL create an IF Statement with the Condition, the THEN-branch statements, and the ELSE-branch statements (empty when ELSE is absent).
2. THE Parser SHALL attach each ELSE to the innermost open IF statement that has no ELSE.
3. THE Parser SHALL parse relational conditions using `=`, `>`, `<`, `>=`, `<=`, `NOT =`, `EQUAL [TO]`, `GREATER [THAN]`, and `LESS [THAN]`, each with optional `IS` and optional `NOT`.
4. THE Parser SHALL parse sign conditions of the form `operand IS [NOT] POSITIVE`, `operand IS [NOT] NEGATIVE`, and `operand IS [NOT] ZERO`, with `IS` optional.
5. THE Parser SHALL give NOT higher precedence than AND, and AND higher precedence than OR.
6. WHEN a Condition contains parentheses, THE Parser SHALL parse the parenthesized sub-condition as a single condition operand.
7. THE Parser SHALL accept an arithmetic Expression on either side of a relational condition.
8. IF a Condition uses an abbreviated combined relation (a relation operator or operand following AND or OR with the subject omitted, such as `A = 1 OR 2`), THEN THE Parser SHALL throw an UnsupportedFeatureException naming abbreviated combined conditions, with the Original_Line_Number and Original_Column of the incomplete operand.
9. IF an IF statement has two ELSE branches or a Condition is malformed, THEN THE Parser SHALL throw a ParseException with the Original_Line_Number and Original_Column of the first Token that does not fit the IF grammar.

### Requirement 14: PERFORM statements

**User Story:** As a developer, I want every supported PERFORM form parsed, so that loops and paragraph calls translate correctly.

#### Acceptance Criteria

1. WHEN the Parser reads `PERFORM para`, THE Parser SHALL create an out-of-line PERFORM Statement naming the paragraph.
2. WHEN the Parser reads `PERFORM para n TIMES`, THE Parser SHALL create an out-of-line PERFORM TIMES Statement with the paragraph name and the count operand (identifier or integer literal).
3. WHEN the Parser reads `PERFORM para UNTIL cond`, THE Parser SHALL create an out-of-line PERFORM UNTIL Statement with the paragraph name and the Condition.
4. WHEN the Parser reads `PERFORM para VARYING i FROM a BY b UNTIL cond`, THE Parser SHALL create an out-of-line PERFORM VARYING Statement with the paragraph name, the control identifier `i`, the FROM operand `a`, the BY operand `b`, and the Condition.
5. WHEN the Parser reads `PERFORM n TIMES statements END-PERFORM`, `PERFORM UNTIL cond statements END-PERFORM`, or `PERFORM VARYING i FROM a BY b UNTIL cond statements END-PERFORM`, THE Parser SHALL create the corresponding inline PERFORM Statement containing the nested statements.
6. THE Parser SHALL accept `WITH TEST BEFORE` before UNTIL in PERFORM UNTIL and PERFORM VARYING as the default test order.
7. IF a PERFORM statement contains THRU, THROUGH, WITH TEST AFTER, or an AFTER phrase of VARYING, THEN THE Parser SHALL throw an UnsupportedFeatureException naming the construct, with the Original_Line_Number and Original_Column of the construct's first keyword.
8. IF a PERFORM statement does not match any supported form, THEN THE Parser SHALL throw a ParseException with the Original_Line_Number and Original_Column of the first Token that does not fit the PERFORM grammar.

### Requirement 15: DISPLAY, ACCEPT, STOP RUN, GOBACK, and CONTINUE

**User Story:** As a developer, I want I/O and termination statements parsed, so that program input, output, and exit points are preserved.

#### Acceptance Criteria

1. WHEN the Parser reads `DISPLAY operand ...`, THE Parser SHALL create a DISPLAY Statement with every operand (identifier, numeric literal, alphanumeric literal, or figurative constant) in source order and the NO ADVANCING flag set to false.
2. WHEN a DISPLAY statement ends with `WITH NO ADVANCING` or `NO ADVANCING`, THE Parser SHALL set the NO ADVANCING flag of the DISPLAY Statement to true.
3. WHEN the Parser reads `ACCEPT identifier`, THE Parser SHALL create an ACCEPT Statement with the target identifier.
4. IF an ACCEPT statement contains a FROM phrase, THEN THE Parser SHALL throw an UnsupportedFeatureException naming ACCEPT FROM, with the Original_Line_Number and Original_Column of the FROM keyword.
5. IF a DISPLAY statement contains an UPON phrase, THEN THE Parser SHALL throw an UnsupportedFeatureException naming DISPLAY UPON, with the Original_Line_Number and Original_Column of the UPON keyword.
6. WHEN the Parser reads `STOP RUN`, `GOBACK`, or `CONTINUE`, THE Parser SHALL create the corresponding Statement.

### Requirement 16: Unsupported constructs

**User Story:** As a modernization developer, I want every construct outside the subset rejected with a clear message, so that Séance never silently skips or guesses at code.

#### Acceptance Criteria

1. IF the source contains an Unsupported_Construct, THEN THE Front_End or THE Validator SHALL throw an UnsupportedFeatureException whose message names the construct and whose line and column identify the construct's first Token.
2. IF the PROCEDURE DIVISION contains a statement beginning with EVALUATE, GO, ALTER, STRING, UNSTRING, INSPECT, CALL, COPY, OPEN, CLOSE, READ, WRITE, REWRITE, DELETE, START, SEARCH, SET, INITIALIZE, or EXIT, THEN THE Parser SHALL throw an UnsupportedFeatureException naming the verb, with the Original_Line_Number and Original_Column of the verb.
3. IF the source contains a COPY statement in any division, THEN THE Front_End SHALL throw an UnsupportedFeatureException naming COPY, with the Original_Line_Number and Original_Column of the COPY keyword.
4. IF the PROCEDURE DIVISION contains a statement beginning with a word that is neither a supported verb nor an unsupported verb listed in criterion 2, THEN THE Parser SHALL throw a ParseException naming the word, with the Original_Line_Number and Original_Column of the word.
5. THE Front_End SHALL produce a Program node only when every construct in the source belongs to the Supported_Subset.

### Requirement 17: Symbol table and semantic validation

**User Story:** As a developer, I want semantic errors caught before translation, so that the translator only receives programs it can translate correctly.

#### Acceptance Criteria

1. WHEN the Validator receives a Program, THE Symbol_Table SHALL index every DataItem and every Paragraph of the Program by upper-case name.
2. IF a statement, Expression, or Condition references a data name that is not declared in WORKING-STORAGE, THEN THE Validator SHALL throw a ParseException naming the unknown identifier, with the Original_Line_Number and Original_Column of the reference.
3. IF two DataItems share a name, two Paragraphs share a name, or a DataItem and a Paragraph share a name, THEN THE Validator SHALL throw a ParseException naming the duplicate, with the Original_Line_Number and Original_Column of the second declaration.
4. IF a Group_Item is used as an operand of MOVE, an arithmetic statement, COMPUTE, DISPLAY, ACCEPT, PERFORM TIMES, PERFORM VARYING, or a Condition, THEN THE Validator SHALL throw an UnsupportedFeatureException naming the Group_Item, with the Original_Line_Number and Original_Column of the reference.
5. IF a PERFORM statement names a paragraph that does not exist in the Program, THEN THE Validator SHALL throw a ParseException naming the unknown paragraph, with the Original_Line_Number and Original_Column of the paragraph reference.
6. IF the PERFORM references among Paragraphs form a cycle, including a Paragraph that PERFORMs itself, THEN THE Validator SHALL throw an UnsupportedFeatureException naming recursive PERFORM and listing the Paragraphs in the cycle, with the Original_Line_Number and Original_Column of the PERFORM statement that closes the cycle.
7. IF the right operand of `**` is not a non-negative integer literal, THEN THE Validator SHALL throw an UnsupportedFeatureException naming the exponent, with the Original_Line_Number and Original_Column of the exponent.
8. IF an arithmetic statement, COMPUTE, PERFORM TIMES count, or PERFORM VARYING control, FROM, or BY operand references an alphanumeric Elementary_Item or an alphanumeric literal, THEN THE Validator SHALL throw a ParseException naming the operand, with the Original_Line_Number and Original_Column of the operand.
9. IF a MOVE sends an alphanumeric item, alphanumeric literal, or SPACES to a numeric Elementary_Item, THEN THE Validator SHALL throw an UnsupportedFeatureException naming alphanumeric-to-numeric MOVE, with the Original_Line_Number and Original_Column of the MOVE statement.
10. IF a MOVE sends a signed numeric item, a numeric item with decimal digits, or a signed or non-integer numeric literal to an alphanumeric Elementary_Item, THEN THE Validator SHALL throw an UnsupportedFeatureException naming the numeric-to-alphanumeric MOVE, with the Original_Line_Number and Original_Column of the MOVE statement.
11. IF a relational condition compares an alphanumeric operand with a numeric operand, or a sign condition tests an alphanumeric operand, THEN THE Validator SHALL throw an UnsupportedFeatureException naming the comparison, with the Original_Line_Number and Original_Column of the condition.
12. IF a VALUE clause gives an alphanumeric literal or SPACES to a numeric Elementary_Item, or a numeric literal to an alphanumeric Elementary_Item, THEN THE Validator SHALL throw a ParseException naming the DataItem, with the Original_Line_Number and Original_Column of the VALUE clause.
13. WHEN a Program satisfies every rule in this requirement, THE Validator SHALL return without throwing and SHALL leave the Program unchanged.

### Requirement 18: COBOL pretty printer and round trip

**User Story:** As a developer, I want an AST printed back to normalized COBOL, so that round-trip properties can test the Parser and the UI can display normalized source.

#### Acceptance Criteria

1. WHEN the Cobol_Printer receives a Program, THE Cobol_Printer SHALL produce fixed-format COBOL source text containing the IDENTIFICATION DIVISION with PROGRAM-ID, the DATA DIVISION with WORKING-STORAGE SECTION when the Program has DataItems, and the PROCEDURE DIVISION.
2. THE Cobol_Printer SHALL write every output line with spaces in the Sequence_Area, a space in the Indicator_Area, and code no longer than column 72.
3. THE Cobol_Printer SHALL print keywords and identifiers in upper case and SHALL print alphanumeric literals with their original case, doubling any delimiter character inside the literal.
4. THE Cobol_Printer SHALL terminate every IF Statement and inline PERFORM Statement it prints with END-IF or END-PERFORM respectively.
5. THE Cobol_Printer SHALL print Expressions and Conditions with parentheses wherever needed to preserve the AST's evaluation order.
6. FOR ALL valid Program ASTs, parsing the Cobol_Printer output with the Front_End SHALL produce a Program structurally equal to the original Program, comparing with the equality check in Requirement 7, criterion 10 (round-trip property).
7. FOR ALL valid Program ASTs, printing the Program, parsing the printed text, and printing again SHALL produce text identical to the first printed text (idempotence property).

### Requirement 19: Error reporting

**User Story:** As a COBOL developer, I want every error to state what went wrong and where, so that I can fix my program without guessing.

#### Acceptance Criteria

1. THE Front_End and THE Validator SHALL report every error as a ParseException or UnsupportedFeatureException carrying a non-empty message, a line, and a column.
2. THE Front_End and THE Validator SHALL set the line of every reported error to the Original_Line_Number of the offending source location, with a value of at least 1.
3. THE Front_End and THE Validator SHALL set the column of every reported error to the Original_Column of the offending source location, with a value of at least 1.
4. IF the source ends before a required element (division, paragraph, statement part, or period), THEN THE Front_End SHALL throw a ParseException that names the expected element, with the line and column set to the position just after the last Token, or line 1 and column 1 when the source has no Tokens.
5. THE Front_End and THE Validator SHALL include in every error message the offending Token's text or the construct name, and, for ParseExceptions raised on unexpected Tokens, a description of the expected element.
6. WHEN the Front_End or the Validator throws an error, THE error SHALL describe the first error in source order that the Front_End or Validator encounters.

### Requirement 20: Robustness against arbitrary input

**User Story:** As the operator of the public demo, I want the parser to fail cleanly on any input, so that hostile or garbled text never crashes or hangs the server.

#### Acceptance Criteria

1. FOR ALL input strings up to 50 KB, THE Front_End followed by THE Validator SHALL either return a Program or throw a SeanceException subtype with a line of at least 1 (robustness property).
2. IF any exception other than a SeanceException subtype arises inside the Front_End or the Validator, THEN THE Front_End or THE Validator SHALL propagate a SeanceException subtype instead.
3. WHEN the Front_End and the Validator process any input string up to 50 KB, THE Front_End and THE Validator SHALL complete within 2 seconds.
4. FOR ALL valid programs, inserting Comment_Lines with indicator `*` at any line positions SHALL produce a Program structurally equal to the Program parsed from the original source, comparing with the equality check in Requirement 7, criterion 10 (comment-insensitivity property).
5. FOR ALL valid programs, replacing the content of the Sequence_Area of any lines or appending any text after column 72 of any lines SHALL produce a Program structurally equal to the Program parsed from the original source, comparing with the equality check in Requirement 7, criterion 10 (sequence-area property).
6. FOR ALL valid generated PIC strings, THE Pic_Parser SHALL return a Typed_Pic whose kind, integer digit count, decimal digit count, signed flag, and length match the values used to generate the PIC string (PIC property).
7. FOR ALL valid programs, changing the letter case of keywords and identifiers outside alphanumeric literals SHALL produce a Program structurally equal to the Program parsed from the original source.

### Requirement 21: Performance

**User Story:** As a hackathon judge, I want translation to feel instant, so that the demo stays responsive.

#### Acceptance Criteria

1. WHEN the Front_End and the Validator process a valid 1,000-line program built from the Supported_Subset, THE Front_End and THE Validator SHALL complete in under 500 milliseconds, measured as the median of 10 runs after 5 warm-up runs in the same JVM.
2. THE test suite SHALL include an automated test that generates a valid 1,000-line program and asserts the timing bound in criterion 1.

### Requirement 22: Test coverage of the front end

**User Story:** As a developer, I want each front-end component covered by unit and property tests, so that regressions are caught by `mvn -q clean verify`.

#### Acceptance Criteria

1. THE test suite SHALL include unit tests named `<ClassName>Test` for the Source_Normalizer, Lexer, Pic_Parser, Parser, Symbol_Table, Validator, and Cobol_Printer.
2. THE test suite SHALL include jqwik property tests named `<ClassName>Properties` for the round-trip, idempotence, robustness, comment-insensitivity, sequence-area, and PIC properties in Requirements 18 and 20, each running at least 100 tries.
3. THE test suite SHALL include at least one test per Unsupported_Construct named in Requirements 8 through 17 that asserts an UnsupportedFeatureException with the expected line and column.
4. THE test suite SHALL include an integration test that runs the Front_End and the Validator on every `.cbl` file in the Sample_Suite and asserts that each produces a Program without error.
5. WHEN a jqwik property finds a counterexample, THE test suite SHALL gain a plain `@Example` regression test reproducing the counterexample before the code fix, and `KIRO_NOTES.md` SHALL gain a one-line entry describing the bug under "Property-based testing: bugs caught".
