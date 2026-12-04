# Implementation Plan: java-translator

## Overview

This plan follows the design's order: first the GnuCOBOL ground truth (dev image, scripts, probes, and the updated Verified_Table), then `seance-runtime` (`CobolNumeric`, `CobolAlphanumeric`, `CobolMath`/`StopRun`/`SizeError`, `CobolIO`), then `NameMapper`, the small front-end fixes the translator needs, `JavaEmitter` in statement groups, `JavaCompilation`, the `Seance` facade, the jqwik properties, and the integration tests.

Rules for every task:

- A task is complete only when `mvn -q clean verify` passes in the repository root, or `mvn test -DexcludedGroups=cobc` when `cobc` is not available locally (`tech.md`). On this machine Maven is called by its full path (see `MEMORY.md`).
- Tests are required; no task is optional.
- The steering documents are binding. No task extends the Supported_Subset. If a task seems to need a construct outside it, stop and raise it.
- No runtime or translator rule may contradict the Verified_Table. If a test and the table disagree, the table wins and the code is fixed.
- When a jqwik property finds a counterexample: add it as an `@Example` regression test in the same `*Properties` class, fix the code, and add a line to `KIRO_NOTES.md` under "Property-based testing: bugs caught".
- A task that adds a class, script, or folder not listed in `structure.md` adds it there in the same task.
- Record decisions not fixed by the spec in `MEMORY.md` and user-visible changes in `CHANGELOG.md`.

## Tasks

- [x] 1. GnuCOBOL ground truth (before any runtime code)
  - [x] 1.1 Create the dev image and scripts
    - Add `Dockerfile.dev` as in the design: `eclipse-temurin:21-jdk`, `apt-get install gnucobol3`, a build step that fails unless `cobc --version` reports 3.x, and a non-root user
    - Add `scripts/cobc-run.sh` and `scripts/cobc-run.ps1`: build the image `seance-cobc-dev` when missing; run `cobc -x` and the binary in a container with `--rm -i --network none` and the file's directory mounted read-only; pass the file name as a positional argument, never spliced into a shell string; pass stdin and stdout through byte for byte (the `.ps1` copies raw streams through `System.Diagnostics.Process`); on compile failure print `COMPILE ERROR` to stdout and diagnostics to stderr and exit non-zero; otherwise exit with the program's status
    - Add `scripts/run-probes.sh` and `scripts/run-probes.ps1`: run every `verification/*.cbl` in name order with its `.in` (or empty stdin), print `PASS`/`FAIL` per probe against `.expected` and exit 1 on any failure; with `--record` / `-Record`, write `.expected` instead
    - Add `.gitattributes` with `verification/*.in -text` and `verification/*.expected -text`
    - Check by hand: build the image, run a hello-world probe through both scripts, and confirm the CRLF bytes of a `.in` file reach the program (for example by displaying the length of an accepted `X(10)` value)
    - Add `Dockerfile.dev`, `scripts/`, and `verification/` to `structure.md`
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 1.1–1.9_

  - [x] 1.2 Write probes for the existing Verified_Table rows
    - Create `verification/T1-…` through `T9-…` as listed in the design's probe table, each displaying every checked value between `[` `]` with a label; add `.in` files for T6 and T9 (T9 with CRLF line endings)
    - Create `verification/README.md` with the probe table (probe, behaviour, table row), the commands to run and record, and a placeholder for the GnuCOBOL version
    - Keep every code line within column 72 (see `MEMORY.md` gotchas) and use only the Supported_Subset, except where a probe deliberately tests a rejected VALUE
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 2.1, 2.4_

  - [x] 1.3 Write the extra probes
    - Create `verification/N1-…` through `N22-…` as listed in the design: MOVE truncation (numeric high-order, decimal, negative zero, alphanumeric), MOVE to alphanumeric, ROUNDED at .5 for positive and negative values with carry, ROUNDED on one of two targets, unsigned fields receiving negative results from every verb, operand roles of every ADD / SUBTRACT / MULTIPLY / DIVIDE form (with operand values chosen so that a swapped role gives a different result), ADD with a receiver that is also an addend, DISPLAY of multiple operands and NO ADVANCING, alphanumeric comparison, PERFORM TIMES count rules, VARYING step truncation, the four VALUE-does-not-fit cases, exponentiation, ACCEPT numeric text forms, division by zero in a condition, sign conditions, and control flow
    - Add each to `verification/README.md`
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 2.2, 2.3, 2.4_

  - [x] 1.4 Run the probes and update the steering
    - Run `scripts/run-probes` with `--record` in the Dev_Image; also run every probe with the local `cobc` 3.2.0 and note any difference
    - Read every `.expected` file and compare it with the design's "Decisions that depend on probe results" table and with `cobol-semantics.md`
    - In `cobol-semantics.md`: record the Dev_Image GnuCOBOL version and the date; set every T-row Status to `VERIFIED`, recording both outputs where 3.1.2 and 3.2.0 differ (the Dev_Image result is the one the runtime follows); add rows N1–N22 with snippet, output, and `VERIFIED`; correct every rule the probes contradict, and replace any remaining **VERIFY** text
    - In `tech.md`: name the apt package `gnucobol3` and note that `gnucobol4` is a 4.0 snapshot that must not be used
    - Update the design's decision table and any affected rule in `design.md` and `requirements.md` to the observed results, and list version-dependent probes in `verification/README.md`
    - Add an entry to `KIRO_NOTES.md` under "Steering" naming each rule the check changed (or stating that none changed)
    - **Stop and ask the user** about N20 (division by zero inside a condition) and any other result that no simple deterministic rule describes, before task 7.4 starts
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 2.5, 2.6, 2.7, 2.8, 2.9_

  - [x] 1.5 Add the `cobc`-tagged probe test
    - `ProbeCobcTest` in `seance-core` (`@Tag("cobc")`, skipped through `CobcAvailability` when `cobc` is not on `PATH`): compile and run each probe with the local `cobc` in a temp directory, feed its `.in`, and compare stdout byte for byte with `.expected` (`COMPILE ERROR` probes must fail to compile); skip version-dependent probes listed in the README with a message
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 20.5_

- [x] 2. CobolNumeric
  - [x] 2.1 Implement `CobolNumeric`
    - In `seance-runtime` package `dev.seance.runtime`: the three constructors with validation, the static pure `fit(x, i, d, signed, rounded)` (scale with DOWN or HALF_UP, `remainder(10^i)`, `abs` when unsigned, canonical zero), `store`, `storeRounded`, `value`, `display`, `digits`, `signum`, accessors, `compareTo` by value, `toString`
    - Follow the Verified_Table as updated in task 1.4, not the design text, where they differ
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 3.1–3.10_

  - [x] 2.2 Write `CobolNumericTest`
    - One parameterized row per Verified_Table row about storing or DISPLAY (T1–T4, T8, T9 store part, N1, N4, N5), with the exact recorded output; constructor validation; `V99` and `SV99` forms; `digits()`; `compareTo` across different scales
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 3.1–3.9, 20.1_

- [x] 3. CobolAlphanumeric
  - [x] 3.1 Implement `CobolAlphanumeric`
    - Constructors with validation, `store` (truncate or pad on the right), `fill`, `value`, `display`, `length`, `toString`, static `compare` with space padding by `char` code
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 4.1–4.6_

  - [x] 3.2 Write `CobolAlphanumericTest`
    - Truncation and padding (N2), `fill` with `' '` and `'0'` (N3), comparison cases from N11, trailing spaces preserved in `display`, characters 0x80–0xFF
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 4.1–4.6, 20.1_

- [x] 4. CobolMath, StopRun, SizeError, CobolIO
  - [x] 4.1 Implement `StopRun`, `SizeError`, and `CobolMath`, with `CobolMathTest`
    - `StopRun` singleton without stack trace and `raise()`; `SizeError` without stack trace
    - `CobolMath.ZERO`, `decimal`, `divide` (`MathContext(38, DOWN)` or the precision task 1.4 recorded; `SizeError` on zero divisor), `power` (exact, `0 ** 0` and large-result rules from N18), `timesCount` (rules from N12)
    - `CobolMathTest`: T4 values through `divide` plus `CobolNumeric.fit`, zero divisor, every N18 case, every N12 case, `StopRun.raise()` throws the same instance
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 6.1–6.7, 20.1_

  - [x] 4.2 Implement `CobolIO`, with `CobolIOTest`
    - Shared lazily created ISO-8859-1 reader and print stream; `bind`; `display` and `displayNoAdvancing` with flush; `acceptInto` for both field types; package-private `parseNumeric` with the grammar recorded for N19
    - `CobolIOTest` with `bind` and byte-array streams: every T6, T9, and N19 input, EOF for both types, NO ADVANCING followed by a newline display (N10), a mixed operand list, bytes 0x80–0xFF round trip, an unknown operand type rejected
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 5.1–5.11, 20.1_

- [x] 5. NameMapper
  - [x] 5.1 Implement `NameMapper`, `JavaNames`, and `LocalScope`
    - In `dev.seance.core.translate`: base mapping (split on hyphens, drop empty parts, camel case, `p`/`f`/`P` digit prefixes), keyword `_` suffix, reserved members and type names, `_2`/`_3` collision suffixes in the fixed order (class, elementary items in declaration order, paragraphs in source order), warnings, ordered `nameMap`, `freshMethod`, and `LocalScope` for loop counters, limits, and temporaries
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 7.1–7.10_

  - [x] 5.2 Write `NameMapperTest`
    - The examples from the requirements and design (`WS-CUST-BAL`, `CALC-INTEREST`, `SIMPLE-INTEREST`, `100-MAIN`), each keyword and reserved-member case (`CLASS`, `RUN`, `MAIN`, `TO-STRING`), class name `STRING`, collisions (`A-1`/`A1`, `WS-X`/`WS--X`, three-way collisions), the warning text, and local names skipping fields named `I`, `J`, `I-MAX`, `SUM`
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 7.1–7.10, 20.1_

- [x] 6. Front-end fixes needed by the translator
  - [x] 6.1 Keep numeric literal spelling and reject signed literals moved to alphanumeric
    - Add `String text` to `NumberLiteral` (old constructors derive it with `toPlainString()`); `ExpressionParser.numberLiteral` passes the token's `raw` text; `CobolPrinter` prints `text`; `AstEquality` still compares `value`
    - `Validator`: a MOVE of a literal whose text starts with `+` or `-` to an alphanumeric item is an `UnsupportedFeatureException` naming the numeric-to-alphanumeric MOVE
    - Tests: parser keeps `007` and `+4.0`; printer round trip of those spellings; new `ValidatorTest` case for `MOVE +5 TO ALNUM`; remove the limitation from `MEMORY.md`; note the change in `CHANGELOG.md`
    - Finish with `mvn -q clean verify` passing, including every existing `cobol-parser` test and property
    - _Requirements: 19.1, 19.2, 19.5_

  - [x] 6.2 Apply the VALUE-fits-PIC results
    - For each N14–N17 case that cobc rejects: `Validator` throws `ParseException` naming the item at the VALUE clause; for each case cobc accepts: record the observed initial value in the design and plan a translator warning (implemented in task 7.1)
    - Tests in `ValidatorTest` for every rejected case and a passing case at each exact limit (`PIC 99 VALUE 99`, `PIC X(3) VALUE 'ABC'`); check that `ProgramArbitraries` only produces fitting values
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 19.3, 19.4, 19.5_

- [x] 7. JavaEmitter
  - [x] 7.1 Class skeleton and data division
    - Add `TranslationException` (extends `SeanceException`, in `dev.seance.core`)
    - Add `SourceWriter` (indentation, `\n` endings, comment escaping of `\` and control characters, Java string escaping, UTF-8-to-ISO-8859-1 conversion of non-ASCII literal text with a warning)
    - `JavaEmitter.emit(Program, SymbolTable, JavaNames)`: import, class Javadoc, one field per elementary item with the rebuilt `// L<n>:` declaration comment and the initializer rules (including ZERO into alphanumeric and accepted non-fitting VALUEs with a warning), group-item comments, `main` catching `StopRun`, `run()` calling `procedureStart()` and the paragraph methods in source order, empty method shells with `// L<n>: NAME.` comments; statements emit only their `// L<n>: <statementText>` comment for now
    - `JavaEmitterTest`: layout for a two-paragraph program with leading statements, field initializers for every PIC/VALUE form, group comments, comment escaping of `\u000a`, string escaping of quotes, backslashes, controls, and 0x80–0xFF
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 8.1–8.8, 13.3, 16.2, 16.3, 16.4, 19.4_

  - [x] 7.2 MOVE, DISPLAY, and ACCEPT
    - Emit every MOVE row of the design's table (numeric targets, alphanumeric targets, SPACES/ZERO fill, digit string from unsigned integer items, literal spelling, several targets in order), DISPLAY with literal spellings and figuratives, NO ADVANCING, and ACCEPT
    - `JavaEmitterTest`: one case per MOVE row, DISPLAY operand kinds, NO ADVANCING, ACCEPT into both kinds
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 9.1–9.7_

  - [x] 7.3 Arithmetic statements and COMPUTE
    - Add `ExpressionEmitter` for expressions (literal, identifier, ZERO, unary minus, `+ - * / **`) as method-call chains
    - Emit all ten ADD / SUBTRACT / MULTIPLY / DIVIDE forms with their operand roles, per-target ROUNDED, the `sum` temporary from `LocalScope` for several receiving fields, and COMPUTE
    - Wrap a DIVIDE or COMPUTE in the size-error `try`/`catch` when it divides by anything other than a non-zero literal
    - `JavaEmitterTest`: one case per arithmetic form, ROUNDED on one of two targets, multi-target temporary, expression grouping (`(A + B) * C`, `A + B * C`, `A - (B - C)`, `- A ** 2`), size-error wrapping present and absent
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 10.1–10.9_

  - [x] 7.4 IF statements and conditions
    - Prerequisite: the user has decided N20 (task 1.4): option 1, the Validator rejects a division in a condition unless the divisor is a single non-zero literal (`ConditionDivisionTest`)
    - Emit IF with optional `else`; numeric relationals with `compareTo`; alphanumeric relationals with `CobolAlphanumeric.compare` and the ZERO/SPACES expansion recorded for N11; sign conditions with `signum()`; `!`, `&&`, `||` with parentheses for `Or` under `And` and around `Not` operands; divisions inside conditions per the N20 decision
    - `JavaEmitterTest`: every relational operator in numeric and alphanumeric form, each sign condition with and without NOT, ZERO and SPACES on either side, nested AND/OR/NOT, empty THEN branch, ELSE present and absent, nested IF
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 11.1–11.6_

  - [x] 7.5 PERFORM forms
    - Emit out-of-line PERFORM as a call; TIMES with a literal count (translation-time `timesCount`) and with an item count (`iMax` evaluated once); UNTIL as `while (!(c))`; VARYING as FROM store, `while`, body, BY store; inline forms with translated bodies; counter names from `LocalScope`, distinct in nested loops
    - `JavaEmitterTest`: all seven PERFORM forms, nested inline loops, a field named `I` next to a TIMES loop
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 12.1–12.5_

  - [x] 7.6 STOP RUN, GOBACK, CONTINUE, and fall-through
    - Emit `StopRun.raise();` for STOP RUN and GOBACK, only the comment for CONTINUE; make sure statements after STOP RUN are still emitted
    - `JavaEmitterTest`: STOP RUN in leading statements, GOBACK in a PERFORMed paragraph, statements after STOP RUN, CONTINUE in an IF branch, `run()` order with and without `procedureStart`
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 13.1–13.5_

  - [x] 7.7 Split oversized methods
    - Add `MethodSplitter` with the weight estimate and 30 KB limit from the design; split paragraph bodies, IF branches, and inline PERFORM bodies into `…Part2`, `…Part3` helpers named by `freshMethod`, innermost first; throw `TranslationException` with the statement's line and column for a single oversized statement
    - `JavaEmitterTest`: a 5,000-statement paragraph and a 5,000-statement IF branch are split, and the helper calls appear in order; an oversized DISPLAY raises `TranslationException`; the samples are not split
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 15.4, 16.5_

- [x] 8. JavaCompilation
  - [x] 8.1 Implement `JavaCompilation`, `CompilationResult`, and `CompilerDiagnostic`
    - System compiler (or `IllegalStateException`), in-memory source, fresh temp output directory, options `--release 21 -classpath <runtime> -proc:none -implicit:none -Xlint:none -nowarn -encoding UTF-8`, diagnostics collected, compile on a 64 MB-stack thread, `close()` deletes the directory
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 14.1–14.6_

  - [x] 8.2 Write `JavaCompilationTest`
    - Runtime entry located with `CobolNumeric.class.getProtectionDomain().getCodeSource().getLocation()` (`structure.md`); a compiling program; a program with a type error, asserting the diagnostic's kind, line, column, and message; a program that uses a runtime class compiled without the runtime entry fails; `close()` removes the directory and is idempotent; a generated program with a 250-level expression compiles; the javac stack thread is used (a deep expression that overflows a default stack in a control test still compiles)
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 14.1–14.6, 20.1_

  - [x] 8.3 Add the Run_Harness and `StatementExecutionTest`
    - `RunHarness` (test code): compile, load output and runtime in a fresh `URLClassLoader` with the platform class loader as parent, `CobolIO.bind` through that loader, invoke `main`, return stdout as ISO-8859-1, under a 5 s preemptive timeout
    - `StatementExecutionTest`: small COBOL programs for every statement form, condition form, and PERFORM form, translated with `NameMapper` + `JavaEmitter`, compiled, and run, with outputs taken from the Verified_Table (including division by zero leaving the field unchanged, VARYING step truncation, TIMES count evaluated once, STOP RUN skipping the rest, fall-through order)
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 9–13, 16.6_

- [x] 9. Seance facade
  - [x] 9.1 Implement `Seance.translate` and `TranslationResult`
    - `dev.seance.core.Seance`: FrontEnd → Validator → NameMapper → JavaEmitter; front-end exceptions pass through unchanged; any non-Seance exception from the last two stages becomes `TranslationException` at the current statement (line 1, column 1 when none) with the cause; `TranslationResult` with ordered unmodifiable `nameMap` and `warnings`
    - Add `Seance`, `TranslationResult`, `TranslationException`, and the `translate/` classes to `structure.md`
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 15.1–15.6_

  - [x] 9.2 Write `SeanceTest` and `TranslationPerformanceTest`
    - `SeanceTest`: a `ParseException` and an `UnsupportedFeatureException` keep their line and column; an internal error is wrapped as `TranslationException` with the cause and the statement's position (inject through a package-private emitter hook); `nameMap` order; warnings for a renamed paragraph and a non-ASCII literal
    - `TranslationPerformanceTest`: `FrontEndPerformanceTest.thousandLineProgram()` translated 5 times to warm up, then 10 measured runs; median under 1 second
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 15.1–15.6, 18.1, 18.2, 20.1_

- [x] 10. Correctness properties (jqwik, at least 100 tries each)
  - [x] 10.1 P1 numeric store invariants
    - `CobolNumericProperties` with the `BigDecimal` and `NumericPics` arbitraries from the design (edge cases included); scale, magnitude, sign, canonical zero after `store` and `storeRounded`
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 3.3, 3.4, 3.5, 20.2_

  - [x] 10.2 P2 numeric store oracle
    - `ReferenceStore` in `seance-runtime` test code, working only on decimal digit strings (no `BigDecimal` arithmetic, no `CobolNumeric` code); property `fit(x, …) == ReferenceStore.fit(x.toPlainString(), …)` for both rounding modes; `@Example`s for T3, T8, N1, N4, N5
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 3.3, 3.4, 20.2_

  - [x] 10.3 P3 store idempotence
    - Storing `value()` again, with and without ROUNDED, changes neither `value()` nor `display()`
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 3.3, 3.4, 20.2_

  - [x] 10.4 P4 ROUNDED versus truncation
    - Difference at most one unit in the last decimal place when nothing overflows; ROUNDED equals HALF_UP followed by the high-order and unsigned rules (or the rule recorded in task 1.4)
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 3.4, 20.2_

  - [x] 10.5 P5 DISPLAY length and shape
    - Numeric: length `i + d + (d > 0 ? 1 : 0) + (signed ? 1 : 0)` and the regex shape; alphanumeric (in `CobolAlphanumericProperties`): length `n`
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 3.7, 4.5, 20.2_

  - [x] 10.6 P6 alphanumeric store
    - Length `n`, prefix `s.substring(0, min(n, len))`, spaces after it
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 4.3, 20.2_

  - [x] 10.7 P13 alphanumeric comparison
    - Sign of `compare` equals the sign of the padded `String.compareTo`; zero exactly when the strings differ only by trailing spaces
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 4.6, 20.2_

  - [x] 10.8 P11 ACCEPT round trip
    - `CobolIOProperties`: a fitting value written as plain text with `\n` or `\r\n` and random surrounding spaces is accepted unchanged; alphanumeric lines are stored as `store` would
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 5.5–5.8, 20.2_

  - [x] 10.9 P12 division precision
    - `CobolMathProperties`: `divide(a, b)` equals test-side long division truncated to 38 significant digits for any non-zero `b`
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 6.3, 20.2_

  - [x] 10.10 P7 NameMapper
    - `NameMapperProperties` with a collision-dense name generator (shared spellings, doubled hyphens, leading digits, keywords, reserved members, Java type names): valid identifiers, never keywords or reserved names, injective, deterministic
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 7.4–7.8, 20.2_

  - [x] 10.11 P8 translator compiles
    - `SeanceProperties`: for any AST from `ProgramArbitraries.arbitraryProgram()`, `JavaEmitter` output compiles with `JavaCompilation`, and `Seance.translate(CobolPrinter.print(ast))` succeeds and compiles
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 16.1, 16.6, 20.2_

  - [x] 10.12 P9 determinism
    - `SeanceProperties`: two `translate` calls on the same printed source give equal results and identical source; two separately built, structurally equal ASTs emit identical text
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 17.1, 17.2, 20.2_

  - [x] 10.13 P10 operand roles
    - `JavaEmitterProperties`: generate `a`, `b`, PICs, and a ROUNDED flag; build one COBOL program applying every ADD / SUBTRACT / MULTIPLY / DIVIDE form (plus `ADD a b TO c d` and `SUBTRACT a b FROM c`) to fresh copies and DISPLAYing each receiving field; translate, compile, run with the Run_Harness; compare each line with the oracle (formula from `cobol-semantics.md`, 38-digit truncated division, `ReferenceStore`, test-side display formatting)
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 10.1–10.7, 20.2_

- [x] 11. Integration tests
  - [x] 11.1 Samples translate, compile, and run
    - `SampleTranslationTest`: every `samples/*.cbl` translates, compiles, and runs to completion in the Run_Harness on a fixed input kept in the test (one line per ACCEPT); fails if `main` throws, output is empty, or a sample has no input entry; a `@Tag("cobc")` variant compares the output with `cobc` on the same input
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 20.3_

  - [x] 11.2 Probes through the translator
    - `ProbeTranslationTest`: every probe whose `.expected` is not `COMPILE ERROR` is translated, run on its `.in`, and must match `.expected` byte for byte; every `COMPILE ERROR` probe must make `Seance.translate` throw a `SeanceException`
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 20.4_

  - [x] 11.3 Golden files for the samples
    - `GoldenFileTest`: the Java for each sample equals `seance-core/src/test/resources/golden/<name>.java`; `-Dseance.updateGolden=true` rewrites the files; review the generated files by hand for readability (names, comments, layout) before committing them
    - Finish with `mvn -q clean verify` passing
    - _Requirements: 8.1–8.8, 17.1_

- [x] 12. Notes and housekeeping
  - Add a "Spec-driven development" entry to `KIRO_NOTES.md` describing how the `java-translator` spec was structured (ground truth first, runtime, name mapping, emitter by statement group, compilation, facade, 13 properties, integration tests), and make sure the "Steering" entry from task 1.4 states what the GnuCOBOL check changed
  - Update `MEMORY.md` (status, decisions, environment notes such as the Docker image name) and `CHANGELOG.md`; confirm `structure.md` lists every new class, script, and folder
  - Finish with `mvn -q clean verify` passing
  - _Requirements: 20.7, 20.8_
