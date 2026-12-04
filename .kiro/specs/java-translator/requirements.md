# Requirements Document

## Introduction

This spec covers the Séance translator: the step that turns a validated COBOL AST into one readable Java 21 source file whose behaviour matches GnuCOBOL. It has three parts, built in this order:

1. **GnuCOBOL ground truth.** A development container with GnuCOBOL, scripts that compile and run a COBOL file in it, and a `verification/` folder of small probe programs. Their real output is recorded in the "Verified against GnuCOBOL" table of `cobol-semantics.md` before any runtime code is written. All runtime behaviour follows that table.
2. **`seance-runtime`.** The zero-dependency library that generated Java uses: `CobolNumeric`, `CobolAlphanumeric`, `CobolIO`, `StopRun`, `SizeError`, and `CobolMath`.
3. **`seance-core` `translate/`.** `NameMapper`, `JavaEmitter`, `JavaCompilation` (in-process compilation of generated source), and the `Seance.translate` facade that runs normalize → lex → parse → validate → emit.

The steering documents in `.kiro/steering/` (`cobol-semantics.md`, `product.md`, `structure.md`, `tech.md`) are binding. This spec reuses the `cobol-parser` spec's AST, `FrontEnd`, `SymbolTable`, `Validator`, `CobolPrinter`, and jqwik generators. It changes the front end only to fix bugs that the translator exposes (Requirement 19) and does not extend the Supported_Subset. Where this document and `cobol-semantics.md` disagree, `cobol-semantics.md` wins, and GnuCOBOL wins over both.

Out of scope: running programs in child processes, comparing COBOL and Java outputs, input generation, the web application, and LLM explanations. Those belong to the `equivalence-checker` and `web-app` specs. Tests in this spec may run trusted generated programs inside the test JVM; production code never does.

## Glossary

- **Supported_Subset**, **Unsupported_Construct**, **SeanceException**, **ParseException**, **UnsupportedFeatureException**, **AST**, **Front_End**, **Validator**, **Symbol_Table**, **Cobol_Printer**, **Elementary_Item**, **Group_Item**, **Statement_Text**, **Original_Line_Number**, **Sample_Program**, **Sample_Suite**, **Cobc**: as defined in the `cobol-parser` requirements.
- **TranslationException**: The SeanceException subtype for a validated program that the translator cannot turn into compilable Java, and for internal translator errors.
- **Dev_Image**: The Docker image defined by `Dockerfile.dev`, built from the same base image and GnuCOBOL package as the production `Dockerfile` will use.
- **Cobc_Run_Script**: `scripts/cobc-run.sh` and its Windows counterpart `scripts/cobc-run.ps1`, which compile and run one `.cbl` file inside the Dev_Image.
- **Probe**: A small COBOL program in `verification/` that demonstrates one behaviour, with an optional `<probe>.in` stdin file and a `<probe>.expected` file holding the recorded GnuCOBOL output.
- **Verified_Table**: The "Verified against GnuCOBOL" table at the end of `cobol-semantics.md`.
- **Runtime**: The `seance-runtime` module, package `dev.seance.runtime`.
- **Numeric_Field**: An instance of `CobolNumeric` described by integer digits `i`, decimal digits `d`, and a signed flag, matching `PIC [S]9(i)[V9(d)]`.
- **Alphanumeric_Field**: An instance of `CobolAlphanumeric` of fixed length `n`, matching `PIC X(n)`.
- **Store_Rules**: The numeric storing rules in `cobol-semantics.md` ("Data semantics", "Storing any value") as confirmed by the Verified_Table: fractional truncation or ROUNDED rounding, high-order truncation, absolute value for unsigned fields, no negative zero.
- **Display_Form**: The text that GnuCOBOL's DISPLAY prints for a field or literal, as recorded in the Verified_Table.
- **Size_Error**: The condition raised when a division has a zero divisor. Without ON SIZE ERROR, GnuCOBOL leaves the receiving field unchanged and continues.
- **Name_Mapper**: The component in `dev.seance.core.translate` that maps COBOL names to Java identifiers.
- **Java_Identifier**: A string that is a legal Java 21 identifier, is not a Java keyword, literal, or restricted identifier, and consists only of ASCII letters, digits, and underscores.
- **Java_Emitter**: The component in `dev.seance.core.translate` that turns a validated Program into Java source text.
- **Generated_Program**: The Java source produced by the Java_Emitter for one COBOL program.
- **Java_Compilation**: The component in `dev.seance.core.translate` that compiles a Generated_Program in-process with `javax.tools.JavaCompiler`.
- **Translator**: The facade `Seance.translate(String)` in `dev.seance.core`, which runs the Front_End, the Validator, the Name_Mapper, and the Java_Emitter.
- **Translation_Result**: The record returned by the Translator: Java source, class name, name map, and warnings.
- **Paragraph_Method**: The Java method generated for one COBOL paragraph.
- **Run_Harness**: A test-only helper that compiles a Generated_Program, runs its `main` in an isolated class loader with given stdin lines, and returns its stdout.

## Requirements

### Requirement 1: GnuCOBOL development container and scripts

**User Story:** As a developer, I want to compile and run any COBOL file with the same GnuCOBOL that production will use, so that the behaviour I record is the behaviour the verifier will compare against.

#### Acceptance Criteria

1. THE Repository SHALL contain a `Dockerfile.dev` that starts from `eclipse-temurin:21-jdk` and installs GnuCOBOL 3.x with apt (package `gnucobol3`; on Ubuntu 24.04, the `gnucobol` metapackage installs the same 3.1.2 release).
2. IF `cobc --version` in the built Dev_Image does not report a 3.x release, THEN THE `Dockerfile.dev` build SHALL fail.
3. THE Repository SHALL contain `scripts/cobc-run.sh` and `scripts/cobc-run.ps1`, each taking the path of one `.cbl` file as its argument.
4. WHEN the Cobc_Run_Script runs and the Dev_Image does not exist locally, THE Cobc_Run_Script SHALL build the Dev_Image from `Dockerfile.dev`.
5. WHEN the Cobc_Run_Script runs, THE Cobc_Run_Script SHALL compile the file with `cobc -x` (default dialect, fixed format) inside a container of the Dev_Image, run the resulting binary with the script's stdin passed through byte for byte, and print the program's stdout byte for byte to the script's stdout.
6. IF compilation fails, THEN THE Cobc_Run_Script SHALL print the line `COMPILE ERROR` to stdout, print the compiler diagnostics to stderr, and exit with a non-zero status.
7. WHEN the program runs to completion, THE Cobc_Run_Script SHALL exit with the program's exit status.
8. THE Cobc_Run_Script SHALL mount the directory of the `.cbl` file read-only and SHALL pass every argument to `docker` as a separate argument, never through an interpolated shell string.
9. THE Repository SHALL contain `scripts/run-probes.sh` and `scripts/run-probes.ps1`, which run every Probe through the Cobc_Run_Script with its `.in` file as stdin (empty stdin when absent), report per Probe whether the output equals the `.expected` file, and, when given `--record` (`-Record` in PowerShell), write the output to the `.expected` file instead.

### Requirement 2: Verification probes and the Verified_Table

**User Story:** As the developer of the runtime, I want every COBOL rule the runtime depends on confirmed by running GnuCOBOL, so that the runtime follows observed behaviour instead of assumptions.

#### Acceptance Criteria

1. THE `verification/` folder SHALL contain one Probe per row of the Verified_Table.
2. THE `verification/` folder SHALL also contain Probes for: MOVE truncation of high-order integer digits, of decimal digits, and of alphanumeric values; ROUNDED at exactly .5 for positive and negative values, including a rounding carry into a new high-order digit; an unsigned field receiving a negative result from each arithmetic verb; the operand roles of every ADD, SUBTRACT, MULTIPLY, and DIVIDE form; and DISPLAY of multiple operands.
3. THE `verification/` folder SHALL also contain the translator-relevant Probes listed in the design: MOVE to alphanumeric from numeric items, numeric literals, and figurative constants; alphanumeric comparison with padding, ZERO, and SPACES; PERFORM TIMES count evaluation and VARYING step truncation; VALUE clauses that do not fit their PIC; exponentiation; ACCEPT of numeric text forms; ADD with a receiving field that is also an addend; and division by zero inside a condition.
4. THE `verification/README.md` file SHALL list every Probe with the behaviour it checks and the Verified_Table row it supports.
5. WHEN the Probes have been run in the Dev_Image, THE `<probe>.expected` file of each Probe SHALL contain the exact stdout that GnuCOBOL produced, or the single line `COMPILE ERROR` when Cobc rejected the Probe.
6. WHEN the Probes have been run, THE Verified_Table SHALL record the GnuCOBOL version of the Dev_Image, the run date, the observed output of every row, and the Status `VERIFIED` for every row.
7. IF a Probe's output contradicts a rule in `cobol-semantics.md`, THEN THE developer SHALL correct that rule in `cobol-semantics.md` and record the change in `KIRO_NOTES.md` under "Steering" before writing runtime code that depends on it.
8. IF the GnuCOBOL version in the Dev_Image produces different output from the previously recorded GnuCOBOL 3.2.0 result, THEN THE Verified_Table SHALL record both results, and the Dev_Image result SHALL be the one the Runtime follows.
9. IF a Probe shows behaviour that no simple deterministic rule describes (for example, division by zero inside a condition), THEN THE developer SHALL stop and raise the behaviour with the user before the dependent translator task starts.

### Requirement 3: CobolNumeric

**User Story:** As the author of generated Java, I want a numeric field type that stores and displays values exactly as GnuCOBOL does, so that translated arithmetic produces the same output.

#### Acceptance Criteria

1. THE Runtime SHALL provide `CobolNumeric` constructors taking integer digits, decimal digits, a signed flag, and optionally an initial value (as a `BigDecimal` or as a decimal string).
2. IF a `CobolNumeric` is constructed with negative digit counts, zero total digits, or more than 18 total digits, THEN THE constructor SHALL throw `IllegalArgumentException`.
3. WHEN a value is stored without ROUNDED, THE Numeric_Field SHALL truncate fractional digits beyond `d` toward zero, keep only the low-order `i` integer digits, store the absolute value when unsigned, and never hold negative zero.
4. WHEN a value is stored with ROUNDED, THE Numeric_Field SHALL round to `d` decimal digits half away from zero and then apply the high-order, unsigned, and negative-zero rules of criterion 3.
5. THE Numeric_Field SHALL always hold a `BigDecimal` with scale exactly `d`.
6. WHEN constructed with an initial value, THE Numeric_Field SHALL store it with the rules of criterion 3; WHEN constructed without one, THE Numeric_Field SHALL hold zero.
7. THE Numeric_Field SHALL produce its Display_Form: a leading `+` or `-` when signed (`+` for zero), then `i` integer digits zero-padded, then, when `d > 0`, a `.` followed by `d` decimal digits.
8. THE Numeric_Field SHALL provide its digit string for MOVE to an alphanumeric field: the `i` integer digits zero-padded, without sign or decimal point.
9. THE Numeric_Field SHALL compare with another value by numeric value, independent of scale.
10. THE Runtime SHALL use `BigDecimal` for every numeric value and SHALL NOT use `double` or `float`.

### Requirement 4: CobolAlphanumeric

**User Story:** As the author of generated Java, I want a fixed-length text field that pads, truncates, and compares like GnuCOBOL, so that text output and comparisons match.

#### Acceptance Criteria

1. THE Runtime SHALL provide `CobolAlphanumeric` constructors taking a length `n` and optionally an initial value; without an initial value the field holds `n` spaces.
2. IF a `CobolAlphanumeric` is constructed with a length below 1, THEN THE constructor SHALL throw `IllegalArgumentException`.
3. WHEN a string is stored, THE Alphanumeric_Field SHALL keep its first `n` characters and pad on the right with spaces to length `n`.
4. WHEN filled with a character, THE Alphanumeric_Field SHALL hold `n` copies of that character.
5. THE Alphanumeric_Field SHALL produce a Display_Form equal to its full `n`-character value, including trailing spaces.
6. WHEN two alphanumeric values are compared, THE Runtime SHALL pad the shorter with spaces to the longer length and compare character by character by character code.

### Requirement 5: CobolIO

**User Story:** As the author of generated Java, I want DISPLAY and ACCEPT helpers that read and write exactly like a GnuCOBOL program, so that the same stdin gives the same stdout.

#### Acceptance Criteria

1. THE Runtime SHALL provide `CobolIO.display(Object... operands)` and `CobolIO.displayNoAdvancing(Object... operands)`, accepting Numeric_Fields, Alphanumeric_Fields, and strings.
2. WHEN `display` is called, THE CobolIO SHALL write the Display_Form of each operand (a string operand as is) with no separator, then a single `\n`, and flush the output.
3. WHEN `displayNoAdvancing` is called, THE CobolIO SHALL write the same text without the trailing `\n` and flush the output.
4. THE Runtime SHALL provide `CobolIO.acceptInto(CobolNumeric)` and `CobolIO.acceptInto(CobolAlphanumeric)`, which read the next line from one stdin reader shared by every ACCEPT in the program.
5. WHEN a line is read, THE CobolIO SHALL strip one trailing `\n` and nothing else: a `\r` before it stays part of the line, as on Linux GnuCOBOL (Verified_Table T9).
6. WHEN the target is an Alphanumeric_Field, THE CobolIO SHALL store the line with the alphanumeric store rules.
7. WHEN the target is a Numeric_Field, THE CobolIO SHALL cut the line to the field's digit count `i + d`, remove every space, comma and `\r`, and, when the rest is valid numeric text per the Verified_Table (`[+-]?(\d+\.?\d*|\.\d+)`), store its value with the Store_Rules (without ROUNDED).
8. IF the target is a Numeric_Field and the line is empty or not valid numeric text, THEN THE CobolIO SHALL store zero.
9. IF stdin is at end of file, THEN THE CobolIO SHALL store zero into a Numeric_Field and spaces into an Alphanumeric_Field.
10. THE CobolIO SHALL decode stdin and encode stdout as ISO-8859-1, so that each byte corresponds to exactly one character.
11. THE Runtime SHALL provide `CobolIO.bind(InputStream, OutputStream)`, which replaces the streams used by later calls; generated code SHALL NOT call it.

### Requirement 6: StopRun, SizeError, and CobolMath

**User Story:** As the author of generated Java, I want small helpers for program termination, division, and powers, so that generated code stays short and matches GnuCOBOL arithmetic.

#### Acceptance Criteria

1. THE Runtime SHALL provide `StopRun`, an unchecked exception without a stack trace, and a static method `StopRun.raise()` that throws it.
2. THE Runtime SHALL provide `SizeError`, an unchecked exception without a stack trace.
3. THE Runtime SHALL provide `CobolMath.divide(BigDecimal dividend, BigDecimal divisor)`, which returns the quotient computed with `MathContext(38, RoundingMode.DOWN)` or the intermediate precision recorded in the Verified_Table.
4. IF the divisor is zero, THEN `CobolMath.divide` SHALL throw `SizeError`.
5. THE Runtime SHALL provide `CobolMath.power(BigDecimal base, long exponent)` for non-negative exponents, returning the exact result, with `0 ** 0` equal to 1 (Verified_Table N18b). The signed 64-bit wrap-around of integer-literal powers (N18d) is applied by the Java_Emitter at translation time, not by the Runtime.
6. THE Runtime SHALL provide `CobolMath.decimal(String)` to create a `BigDecimal` from a literal, a `CobolMath.ZERO` constant, and `CobolMath.timesCount(BigDecimal)` that converts a PERFORM TIMES count to a non-negative `long` per the Verified_Table.
7. THE Runtime SHALL have zero dependencies outside test scope.

### Requirement 7: Name mapping

**User Story:** As a developer reading the generated Java, I want COBOL names turned into conventional, readable Java names, so that the code looks hand-written.

#### Acceptance Criteria

1. THE Name_Mapper SHALL map a data name or paragraph name to lower camel case by splitting on hyphens, lower-casing every part, and capitalizing the first letter of every part after the first (`WS-CUST-BAL` → `wsCustBal`, `CALC-INTEREST` → `calcInterest`).
2. THE Name_Mapper SHALL map the PROGRAM-ID to upper camel case (`SIMPLE-INTEREST` → `SimpleInterest`).
3. WHEN a mapped paragraph name starts with a digit, THE Name_Mapper SHALL prefix it with `p`; WHEN a mapped data name starts with a digit, THE Name_Mapper SHALL prefix it with `f`; WHEN a mapped class name starts with a digit, THE Name_Mapper SHALL prefix it with `P`.
4. WHEN a mapped name is a Java keyword, literal, or restricted identifier, THE Name_Mapper SHALL append `_` to it.
5. THE Name_Mapper SHALL keep the member names `main`, `run`, `procedureStart`, and the names of the methods of `java.lang.Object` out of the field and method namespace.
6. WHEN the class name equals the simple name of a type the Generated_Program refers to (`String`, `CobolNumeric`, `CobolAlphanumeric`, `CobolIO`, `CobolMath`, `StopRun`, `SizeError`), THE Name_Mapper SHALL append `Program` to it.
7. WHEN a mapped field or method name is already taken by an earlier name or a reserved name, THE Name_Mapper SHALL append `_2`, `_3`, and so on, choosing the smallest suffix not yet taken, processing elementary data items in declaration order and then paragraphs in source order.
8. THE Name_Mapper SHALL produce, for every name, a Java_Identifier, and SHALL map distinct COBOL names of one program to distinct Java_Identifiers.
9. WHEN the Name_Mapper changes a name by rule 4, 6, or 7, THE Name_Mapper SHALL add a warning naming the COBOL name and the Java name chosen.
10. THE Name_Mapper SHALL provide local variable names for generated code that differ from every field and method name of the Generated_Program.

### Requirement 8: Generated class structure

**User Story:** As a developer reading the generated Java, I want one tidy class whose fields and methods mirror the COBOL program, so that I can trace any line back to the original.

#### Acceptance Criteria

1. THE Java_Emitter SHALL produce one `public final class` in the default package, named by the Name_Mapper from the PROGRAM-ID, whose only import is `dev.seance.runtime.*`.
2. THE Java_Emitter SHALL emit one `private final` field per Elementary_Item, of type `CobolNumeric` or `CobolAlphanumeric`, initialized from the item's PIC and VALUE (numeric zero or alphanumeric spaces when there is no VALUE).
3. THE Java_Emitter SHALL emit no field for a Group_Item and SHALL emit a comment line naming the Group_Item and its Original_Line_Number at its position in the field list.
4. THE Java_Emitter SHALL emit one `private void` Paragraph_Method per paragraph and, when the program has statements before the first paragraph, a `private void procedureStart()` method holding them.
5. THE Java_Emitter SHALL emit a `private void run()` method that calls `procedureStart()` (when present) and then every Paragraph_Method in source order.
6. THE Java_Emitter SHALL emit a `public static void main(String[] args)` method that creates an instance, calls `run()`, and catches `StopRun` so that the program ends normally.
7. THE Java_Emitter SHALL emit, before the Java code of every statement, a comment of the form `// L<Original_Line_Number>: <Statement_Text>`, and before every field and Paragraph_Method a comment with the Original_Line_Number of its declaration.
8. THE Java_Emitter SHALL use 4-space indentation and `\n` line endings.

### Requirement 9: MOVE, DISPLAY, and ACCEPT translation

**User Story:** As a modernization developer, I want data movement and I/O translated with exact COBOL semantics, so that the Java prints the same text as the COBOL.

#### Acceptance Criteria

1. WHEN a MOVE has a numeric receiving field, THE Generated_Program SHALL store the source value (numeric item, numeric literal, or ZERO) with the Store_Rules without ROUNDED.
2. WHEN a MOVE has an alphanumeric receiving field and an alphanumeric source (item or literal), THE Generated_Program SHALL store the source text with the alphanumeric store rules.
3. WHEN a MOVE has an alphanumeric receiving field and SPACES or ZERO as its source, THE Generated_Program SHALL fill the field with spaces or with `0` characters respectively.
4. WHEN a MOVE has an alphanumeric receiving field and an unsigned integer numeric item as its source, THE Generated_Program SHALL store the item's digit string; WHEN the source is an unsigned integer literal, THE Generated_Program SHALL store the literal's digits as written in the source.
5. WHEN a MOVE has several receiving fields, THE Generated_Program SHALL move the source to each in source order.
6. WHEN the Java_Emitter translates DISPLAY, THE Generated_Program SHALL pass the operands in source order: fields as fields, alphanumeric literals as their text, numeric literals as their source spelling, ZERO as `"0"`, and SPACES as `" "`; and SHALL call `displayNoAdvancing` exactly when the statement has WITH NO ADVANCING.
7. WHEN the Java_Emitter translates `ACCEPT x`, THE Generated_Program SHALL call `CobolIO.acceptInto` with the field of `x`.

### Requirement 10: Arithmetic translation

**User Story:** As a modernization developer, I want every arithmetic form translated with the right operand roles, rounding, and truncation, so that the Java computes the same numbers as the COBOL.

#### Acceptance Criteria

1. THE Generated_Program SHALL compute `ADD a b TO c` as `c = c + (a + b)`, and for several receiving fields SHALL, for each receiving field in source order, read the sending operands again, sum them, and add the sum to that field (Verified_Table N6, N6b: `ADD P TO P Q` adds the new P to Q).
2. THE Generated_Program SHALL compute `ADD a b GIVING c` as `c = a + b`.
3. THE Generated_Program SHALL compute `SUBTRACT a b FROM c` as `c = c - (a + b)`, and `SUBTRACT a b FROM x GIVING c` as `c = x - (a + b)`.
4. THE Generated_Program SHALL compute `MULTIPLY a BY b` as `b = a * b`, and `MULTIPLY a BY b GIVING c` as `c = a * b`.
5. THE Generated_Program SHALL compute `DIVIDE a INTO b` as `b = b / a`, `DIVIDE a INTO b GIVING c` as `c = b / a`, and `DIVIDE a BY b GIVING c` as `c = a / b`.
6. THE Generated_Program SHALL compute `COMPUTE x = expr` with exact `+`, `-`, `*`, unary minus, and `**`, with division through `CobolMath.divide`, following the AST's evaluation order.
7. THE Generated_Program SHALL store each arithmetic result with the Store_Rules, rounding only for a receiving field followed by ROUNDED.
8. WHEN a division in a DIVIDE or COMPUTE statement has a zero divisor at run time, THE Generated_Program SHALL leave the receiving field unchanged and continue with the next statement.
9. THE Generated_Program SHALL not perform intermediate rounding or truncation other than the division precision of Requirement 6, criterion 3.

### Requirement 11: IF and condition translation

**User Story:** As a modernization developer, I want conditions translated with COBOL comparison rules, so that every branch goes the same way as in GnuCOBOL.

#### Acceptance Criteria

1. WHEN the Java_Emitter translates an IF statement, THE Generated_Program SHALL contain a Java `if` with the translated condition, the THEN-branch statements, and an `else` block exactly when the ELSE branch is non-empty.
2. WHEN a relational condition has two numeric operands (numeric items, numeric literals, arithmetic expressions, or ZERO), THE Generated_Program SHALL compare them by numeric value.
3. WHEN a relational condition has an alphanumeric operand (alphanumeric item, alphanumeric literal, or SPACES), THE Generated_Program SHALL compare the operands as alphanumeric values with space padding, using the expansion of ZERO and SPACES recorded in the Verified_Table.
4. WHEN the Java_Emitter translates a sign condition, THE Generated_Program SHALL test whether the operand's value is greater than, less than, or equal to zero, negated when the condition has NOT.
5. THE Generated_Program SHALL translate NOT, AND, and OR to Java `!`, `&&`, and `||`, adding parentheses wherever needed to keep the AST's grouping.
6. THE Validator SHALL reject, with an UnsupportedFeatureException at the divisor, any condition (IF, PERFORM UNTIL, PERFORM VARYING ... UNTIL) that contains a division whose divisor is not a single non-zero numeric literal, because GnuCOBOL's result for a zero divisor there is inconsistent (Verified_Table rows N20 to N20d). The check is syntactic, and the Java_Emitter therefore never sees such a condition.

### Requirement 12: PERFORM translation

**User Story:** As a modernization developer, I want every PERFORM form translated to an equivalent Java call or loop, so that loops run the same number of times as in COBOL.

#### Acceptance Criteria

1. WHEN the Java_Emitter translates `PERFORM para`, THE Generated_Program SHALL call the Paragraph_Method of `para`, which runs only that paragraph and returns.
2. WHEN the Java_Emitter translates a PERFORM TIMES form, THE Generated_Program SHALL evaluate the count once before the first iteration, convert it with the `CobolMath.timesCount` rule (applied at translation time for a literal count), and run the paragraph or inline body that many times in a `for` loop.
3. WHEN the Java_Emitter translates a PERFORM UNTIL form, THE Generated_Program SHALL test the condition before each iteration and run the paragraph or inline body while the condition is false.
4. WHEN the Java_Emitter translates `PERFORM ... VARYING i FROM a BY b UNTIL c`, THE Generated_Program SHALL store `a` into `i` with the Store_Rules, then, while `c` is false, run the paragraph or inline body and store `i + b` into `i` with the Store_Rules, reading the current value of `b` at each step.
5. THE Generated_Program SHALL use loop variable names supplied by the Name_Mapper, distinct from every field and from every enclosing loop variable.

### Requirement 13: Termination and fall-through

**User Story:** As a modernization developer, I want program flow between paragraphs and program termination to match COBOL, so that the Java runs the same statements in the same order.

#### Acceptance Criteria

1. WHEN the Java_Emitter translates STOP RUN or GOBACK, THE Generated_Program SHALL call `StopRun.raise()`.
2. WHEN `StopRun` is thrown anywhere in a Generated_Program, THE Generated_Program SHALL skip every remaining statement and return from `main` normally.
3. WHEN the last paragraph finishes without STOP RUN or GOBACK, THE Generated_Program SHALL return from `main` normally.
4. WHEN the Java_Emitter translates CONTINUE, THE Generated_Program SHALL contain only the statement's comment and no executable code for it.
5. THE Java_Emitter SHALL translate statements that follow STOP RUN or GOBACK in the same paragraph, and the Generated_Program SHALL still compile.

### Requirement 14: In-process compilation

**User Story:** As the developer of the equivalence checker, I want generated source compiled in-process against only the runtime, so that verification can run it without a build tool.

#### Acceptance Criteria

1. THE Java_Compilation SHALL compile a Generated_Program with the system `javax.tools.JavaCompiler` into a fresh temporary directory, with `--release 21` and a classpath containing only the given runtime classpath entry.
2. WHEN compilation succeeds, THE Java_Compilation SHALL return a result holding the output directory.
3. IF compilation fails, THEN THE Java_Compilation SHALL return a result holding every compiler diagnostic with its kind, line, column, and message, and SHALL not throw.
4. THE compilation result SHALL delete its temporary directory when closed.
5. IF no system Java compiler is available, THEN THE Java_Compilation SHALL throw an `IllegalStateException` stating that a JDK is required.
6. THE Java_Compilation SHALL run the compiler on a thread with a stack large enough to compile the deepest expression the Front_End accepts.

### Requirement 15: Translation facade and errors

**User Story:** As the developer of the web app, I want one call that turns COBOL source into Java or a precise error, so that the translate endpoint stays thin.

#### Acceptance Criteria

1. THE Translator SHALL provide `Seance.translate(String cobolSource)`, which runs the Front_End, the Validator, the Name_Mapper, and the Java_Emitter in that order and returns a Translation_Result.
2. THE Translation_Result SHALL hold the Java source, the class name, a name map from each Elementary_Item name and paragraph name to its Java_Identifier in declaration order, and the list of warnings.
3. IF the source is malformed or uses an Unsupported_Construct, THEN THE Translator SHALL throw the ParseException or UnsupportedFeatureException raised by the Front_End or the Validator, unchanged.
4. IF a single statement is too large to fit in one Java method, THEN THE Translator SHALL throw a TranslationException naming the statement, with its Original_Line_Number and column.
5. IF any exception other than a SeanceException arises inside the Name_Mapper or the Java_Emitter, THEN THE Translator SHALL throw a TranslationException with the original exception as its cause and the line and column of the statement being translated (line 1, column 1 when none).
6. THE TranslationException class SHALL extend SeanceException and live in `dev.seance.core`.

### Requirement 16: Generated code always compiles

**User Story:** As a hackathon judge, I want every program Séance accepts to produce Java that compiles, so that the demo never shows broken output.

#### Acceptance Criteria

1. FOR ALL programs that the Validator accepts, THE Translator SHALL either return a Generated_Program that the Java_Compilation compiles without errors, or throw a TranslationException as in Requirement 15, criterion 4.
2. THE Java_Emitter SHALL escape alphanumeric literal text in Java string literals so that every character, including quotes, backslashes, and control characters, reaches the runtime unchanged.
3. THE Java_Emitter SHALL write comment text so that no character sequence in the COBOL source (such as `\u` followed by hex digits) changes how javac reads the Generated_Program.
4. WHEN an alphanumeric literal contains a character outside ASCII, THE Java_Emitter SHALL emit the bytes of its UTF-8 encoding as one ISO-8859-1 character each and SHALL add a warning naming the line.
5. WHEN a paragraph body or nested statement list is too large for one Java method, THE Java_Emitter SHALL move consecutive statements into helper methods called in order, without changing behaviour.
6. THE Generated_Program SHALL compile with only the Runtime on the classpath.

### Requirement 17: Deterministic translation

**User Story:** As a developer, I want the same COBOL to give byte-identical Java every time, so that diffs, caches, and tests are stable.

#### Acceptance Criteria

1. WHEN the Translator translates the same source twice, in the same JVM or in different JVMs, THE two Translation_Results SHALL be equal, including identical Java source text.
2. THE Generated_Program SHALL contain no timestamps, absolute paths, random values, or other content that does not come from the source text.

### Requirement 18: Performance

**User Story:** As a hackathon judge, I want translation to feel instant, so that the Summon button responds immediately.

#### Acceptance Criteria

1. WHEN the Translator translates a valid 1,000-line program built from the Supported_Subset, THE Translator SHALL complete in under 1 second, measured as the median of 10 runs after 5 warm-up runs in the same JVM.
2. THE test suite SHALL include an automated test that asserts the bound in criterion 1.

### Requirement 19: Front-end fixes required by translation

**User Story:** As the developer of the translator, I want the AST to keep every detail that changes program output, so that the translator never has to guess.

#### Acceptance Criteria

1. THE AST NumberLiteral node SHALL record the literal's source spelling (for example `007` and `+4.0`) in addition to its value, and THE Cobol_Printer SHALL print that spelling.
2. IF a MOVE sends a numeric literal written with a sign (including `+`) to an alphanumeric Elementary_Item, THEN THE Validator SHALL throw an UnsupportedFeatureException naming the numeric-to-alphanumeric MOVE, as `cobol-semantics.md` requires.
3. IF the Verified_Table shows that Cobc rejects a VALUE clause that does not fit its PIC (N17: a negative VALUE for an unsigned item), THEN THE Validator SHALL throw a ParseException naming the DataItem, with the line and column of the VALUE clause. THE Validator SHALL also reject `PERFORM n TIMES` where n is not an integer item or literal (N12b, N12c).
4. IF the Verified_Table shows that Cobc accepts a VALUE clause that does not fit its PIC (N14 to N16: too many characters, integer digits, or decimals, stored as a normal store would), THEN THE Generated_Program SHALL initialize the field with the observed rule and THE Translator SHALL add a warning naming the DataItem.
5. WHEN a front-end fix is made, THE `cobol-parser` tests SHALL keep passing, with any test that asserted the old behaviour updated and noted in `CHANGELOG.md`.

### Requirement 20: Tests and notes

**User Story:** As a developer, I want the translator and runtime covered by example, property, and integration tests, so that regressions are caught by `mvn -q clean verify`.

#### Acceptance Criteria

1. THE test suite SHALL include unit tests named `<ClassName>Test` for `CobolNumeric`, `CobolAlphanumeric`, `CobolIO`, `CobolMath`, `NameMapper`, `JavaEmitter`, `JavaCompilation`, and `Seance`.
2. THE test suite SHALL include the jqwik properties defined in the design, each in a class named `<ClassName>Properties` and running at least 100 tries.
3. THE test suite SHALL include an integration test that translates every Sample_Program, compiles it with the Java_Compilation, runs it with the Run_Harness on a fixed input, and asserts that it ends normally with non-empty output.
4. THE test suite SHALL include a test that translates every Probe whose `.expected` file is not `COMPILE ERROR`, runs it with the Run_Harness on its `.in` file, and asserts that the output equals the `.expected` file; and that asserts the Translator rejects every Probe whose `.expected` file is `COMPILE ERROR`.
5. THE test suite SHALL include a `@Tag("cobc")` test that runs every Probe with Cobc and compares the output with its `.expected` file, skipping itself when Cobc is not on `PATH`.
6. WHEN a jqwik property finds a counterexample, THE test suite SHALL gain a plain `@Example` regression test reproducing it before the fix, and `KIRO_NOTES.md` SHALL gain a one-line entry under "Property-based testing: bugs caught".
7. WHEN the final task of this spec is completed, THE `KIRO_NOTES.md` file SHALL contain an entry under "Spec-driven development" describing how this spec was structured and an entry under "Steering" describing what the GnuCOBOL check changed.
8. WHEN a task adds a class, script, or folder that `structure.md` does not list, THE same task SHALL add it to `structure.md`.
