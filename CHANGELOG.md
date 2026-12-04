# Changelog

All notable changes to Séance are recorded here. Format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/); the project is pre-release, so entries
accumulate under **Unreleased** until the first tagged version. Numbers in parentheses are
`cobol-parser` task IDs.

## [Unreleased]
### Changed (input generation)
- Verify: an alphanumeric ACCEPT target that a condition compares with literals (IF, PERFORM UNTIL, PERFORM VARYING ... UNTIL, any operand order, inside AND / OR / NOT) now gets one of those literals, cut to the field length, in half of its generated lines, and input `k` starts with literal `k`, so every literal is tried once the run count reaches the number of literals (at most 16 per item). A menu loop such as `PERFORM ... UNTIL WS-AGAIN = 'N' OR WS-AGAIN = 'n'` no longer runs out of input and ends INCONCLUSIVE. Targets without literals get exactly the same inputs as before for the same seed; the inputs of the six bundled samples are unchanged. Translation, comparison and verdicts are unchanged.
- `seance-core`: `InputSchema.literals()` and `literalsFor(name)`; the two existing `InputSchema` constructors still work.
### Added (open a file, download the Java)
- COBOL editor: **Open .cbl file** next to the sample picker, and drag and drop onto the editor (dashed highlight). Accepts `.cbl`, `.cob`, `.cobol` and `.txt` up to 50 KB (checked before reading), read as UTF-8; warns about invalid UTF-8 (other encodings such as EBCDIC are not supported) and about tab characters, without changing the text. Opening a file asks before replacing edited text, clears the previous Java, explanation and verification, and shows the file name in the editor header.
- Java panel: **Download .java** (`<className>.java`, UTF-8, LF, exactly the displayed text, through a Blob URL that is revoked afterwards), enabled only after a successful Summon and disabled again once the COBOL changes; **Download runtime jar** and a "How to run" section with the `javac` and `java` commands.
- `GET /download/seance-runtime.jar`: the jar at `SEANCE_RUNTIME_JAR` as an `application/java-archive` attachment, cacheable for an hour with `Last-Modified`; 404 with an error body when the file is missing; not rate limited. The smoke-test scripts check it.
- `docs/UI-CHECKLIST.md`: manual checks for opening files and downloading.
### Added (test cases view)
- `seance-core`: `VerificationReport.runRecords()`, one `RunRecord` per executed run in order (index, input lines, outcome MATCHED / MISMATCHED / TIMEOUT / CRASHED / INCONCLUSIVE, the comparison the counts are made of, and details: both run kinds, outputs, `truncated`, first differing line, per-run milliseconds). Each output is cut to 100 lines and 4 KB, a MATCHED run stores its output once, and after about 1 MB the remaining runs keep only index, input and outcome (`detailsOmitted`). Verification behaviour, verdicts, counts, failures and the minimal counterexample are unchanged; the old `VerificationReport` constructor still works and gives an empty list.
- `POST /api/verify` and `/api/haunt` return `runRecords`; the schema is in the README.
- Verification panel: a collapsed "Show test cases (N)" toggle under the verdict with All / Failed / Timeout filters, one row per run (number, status badge, input), rows that expand to the inputs and the outputs (one block when GnuCOBOL and Java agree, side by side with the first differing line highlighted otherwise), "Copy input", and notes for cut or omitted output. Row bodies are built only when opened.

### Changed (CI)
- Verification: a separate compile timeout for cobc and the Java compile (`SEANCE_COMPILE_TIMEOUT`, default 30 s, 1 to 600); runs keep 5 s each. The Java compile had no limit before. The properties that run real programs use a 20 s per-run timeout.
- GitHub Actions: CI (fast tests, the cobc suite in Docker, the production image), a weekly thorough tier, and a deploy workflow that deploys the exact commit CI tested.

### Added (web-app, Haunt the Java; live since commit 82db31e)
- `POST /api/haunt` `{ source, runs?, seed? }` and a "Haunt the Java" button: the server translates the COBOL, picks one single-site mutant of its own translation with the seed, verifies it against GnuCOBOL, and returns the verify shape plus `mutation{ operator, line, original, mutated }`. Any field other than `source`, `runs` and `seed` gives 400, so no Java is ever accepted from the client; a program with no mutation site gives 422; haunt requests share the verify rate limit.
- `seance-core`: `JavaMutator` moved from test code to `dev.seance.core.verify` (public `Operator`, `Mutant`, `mutants`, new `all`), and `Verifier.verifyMutant(cobol, options, mutant)`, which accepts only a mutant of the program's own translation. `Verifier.verify` now delegates to a shared private method; its behaviour is unchanged.

### Added (web-app)
- `seance-web`: JSON API (`/api/translate`, `/api/verify`, `/api/explain`, `/api/samples`, `/api/health`) where every error is `{ error, line, column }`; 50 KB source and 128 KB body limits; per-client rate limits on verify and explain; CSP, `nosniff` and `no-referrer` on every response.
- Explanations: `dev.seance.core.explain` (`ExplanationService`, `Explanation`, `ExplanationRequest`, `ExplanationResult`, `NoOpExplanationService`); an OpenRouter client that requests only `:free` models under a daily cap; a bounded parser for model output; an LRU cache with single-flight; stored explanations for the six samples (`samples/*.explain.json`) and `scripts/regenerate-explanations.*`.
- Static UI (no build step): Summon, Java view with syntax highlighting and COBOL-to-Java line linking, verification panel with the minimal counterexample, explanation panel labelled AI-generated, candle theme with reduced-motion support.
- Production `Dockerfile` (non-root, tini, health check), `deploy/` (Compose with sandbox limits, Caddy with automatic HTTPS), `scripts/smoke-test.*`, `docs/DEPLOY.md`, `README.md`.
- `seance-core` publishes its test classes as a test-jar for the `seance-web` tests.

### Added
- java-translator: `seance-runtime` (`CobolNumeric`, `CobolAlphanumeric`, `CobolIO`, `CobolMath`, `StopRun`, `SizeError`); `NameMapper`, `JavaEmitter`, `MethodSplitter`, `JavaCompilation`, `Seance.translate`; `Dockerfile.dev`, `scripts/`, and `verification/` probes with recorded GnuCOBOL 3.2.0 output.
- equivalence-checker: `Seance.verify` returns a `VerificationReport` (verdict PASSED, FAILED, INCONCLUSIVE, UNAVAILABLE or BUSY, per-run failures, a shrunk failing input, timings) after running the original through GnuCOBOL and the generated Java on the same seeded inputs; `-Pthorough` test tier; `scripts/test-in-docker.*`. Classes: `dev.seance.core.verify` (`CobcRunner`, `JavaRunner`, `InputGenerator`, `EquivalenceChecker`, `Shrinker`, `Verifier`), `Seance.verify`, `BatchHarness` in `seance-runtime`, test tiers (`-Pthorough`), `Dockerfile.test` and `scripts/test-in-docker.*`.
### Fixed (equivalence-checker)
- Parser: an `IF` without a statement, and an `ELSE` without a statement, are now `ParseException`s, as in GnuCOBOL (an empty THEN before a non-empty ELSE stays valid).
- Parser: `NOT` in front of a condition with its own `NOT` (`NOT A NOT = B`) is a `ParseException`; `CobolPrinter` writes `NOT (A NOT = B)`.
- Translator: `DISPLAY` of a zero-length literal (`''`) shows one space, as GnuCOBOL does (probe N26).
### Changed (equivalence-checker)
- `InputGenerator` adds the numeric constants of the program's conditions and their neighbours to the boundary values.
- A GnuCOBOL compiler crash gives the verdict INCONCLUSIVE, not FAILED.
### Changed (java-translator)
- `NumberLiteral` keeps its source spelling (`text`); the printer prints it.
- Unary minus now binds tighter than `**` (`- X ** 2` is `(- X) ** 2`), as GnuCOBOL does; the printer writes `- (X ** 2)` for the other shape. `ParserTest` and `CobolPrinterTest` updated.
- The Validator rejects `PERFORM item TIMES` with a decimal item, a negative VALUE on an unsigned item, and `MOVE +5 TO alphanumeric`.
- The Validator rejects a division inside a condition (IF, PERFORM UNTIL, PERFORM VARYING ... UNTIL) unless the divisor is a single non-zero numeric literal: `UnsupportedFeatureException` at the divisor, with the workaround in the message. GnuCOBOL's result for a zero divisor there is inconsistent (probes N20 to N20d). `ConditionDivisionTest` and `DivisionInConditionCobcTest` cover it; `ProgramArbitraries` divides in conditions only by non-zero literals.
- `FrontEndPerformanceTest.thousandLineProgram()` is public (reused by the translator performance test).
### Added (cobol-parser)
- Maven multi-module build: parent `pom.xml` (Java 21; JUnit 5, AssertJ, jqwik and the Spring Boot BOM
  under `dependencyManagement`) with modules `seance-runtime`, `seance-core`, `seance-web`. The runtime
  and web modules are empty placeholders. (1.1)
- `CobcAvailability` test helper that skips `@Tag("cobc")` tests when `cobc` is not on `PATH`. (1.1)
- `.gitignore` and `KIRO_NOTES.md` with the required headings; `BuildStructureTest`. (1.2, 1.3)
- Exception hierarchy `SeanceException`, `ParseException`, `UnsupportedFeatureException`. (2.1)
- `SourceNormalizer` for fixed-format source, with `SourceNormalizerTest`. (2.2, 2.3)
- `Lexer`, `Token`, `TokenType`, with `LexerTest`. (3.1, 3.2)
- `PicParser` and the `TypedPic` records, with `PicParserTest`. (4.1, 4.2)
- Immutable AST in `dev.seance.core.ast` and `AstEquality`, with `AstEqualityTest`. (5.1–5.3)
- Recursive-descent `Parser` and `FrontEnd`: IDENTIFICATION / ENVIRONMENT / DATA (WORKING-STORAGE)
  / PROCEDURE divisions, every statement of the subset, expressions with COBOL precedence,
  conditions, IF / inline PERFORM scope rules, and rejection of every unsupported construct with its
  position. `ParserTest` covers each form and error branch. (7.1–8.10)
- Six sample programs in `samples/` (simple interest, compound interest, payroll, grade calculator,
  savings goal, tax calculator) with descriptions; `SampleCoverageTest`, `SampleSuiteTest`, and the
  `cobc`-tagged `SampleCobcTest`. (10.1–10.3, 16.1)
- `SymbolTable` and `Validator` (unknown and duplicate names, group-item misuse, unknown paragraphs,
  recursive PERFORM cycles, `**` exponents, numeric/alphanumeric misuse, MOVE type rules, VALUE/PIC
  agreement), with `SymbolTableTest` and `ValidatorTest`. (11.1–11.6)
- Exception boundaries in `FrontEnd` and `Validator`, with unguarded entry points for tests. (11.7)
- `CobolPrinter`, printing an AST as fixed-format COBOL with minimal parentheses, with
  `CobolPrinterTest`. (13.1–13.3)
- jqwik generators (`ProgramArbitraries`, `PicArbitraries`, `TextArbitraries`) and the eight
  properties: round trip, idempotence, robustness, comment / sequence-area / case insensitivity,
  PIC fidelity, validator acceptance. (14.1–14.9)
- `FrontEndPerformanceTest`, `UnsupportedConstructsTest` (one case per unsupported construct, 67
  cases), `FrontEndTest` (error reporting). (16.2–16.4)
- `MEMORY.md` (working notes and decisions) and this changelog.

### Changed
- `.kiro/steering/cobol-semantics.md`: replaced every **VERIFY** item with behaviour observed in
  GnuCOBOL 3.2.0 and filled in the "Verified against GnuCOBOL" table. The DISPLAY form of numeric items
  was corrected (GnuCOBOL prints the decimal point: `012.50`, not `01250`).
- `FrontEnd` now reports the first error in source order across the normalizer, lexer and parser:
  normalizer and lexer errors are held back while the preceding tokens are parsed.
