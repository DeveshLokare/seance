# Memory

Working notes for whoever (human or agent) picks up this repository next. Keep it short and current:
update the status, add decisions when you make them, delete notes that stop being true.
History of changes goes in `CHANGELOG.md`; Kiro-usage notes for the submission go in `KIRO_NOTES.md`.

## Current status
- Spec `.kiro/specs/cobol-parser`: **all tasks done** (1–18). `mvn -q clean verify` passes:
  512 tests, 0 skipped (with cobc set up as below).
- Spec `.kiro/specs/java-translator`: **all tasks done**. A division in a condition is rejected by the
  Validator unless the divisor is a single non-zero literal (user decision, probes N20 to N20d).
  `mvn -o verify`: 929 core + 154 runtime tests, 2 skipped (CR probes on Windows). `clean` can fail on
  Windows when OneDrive or a stray java process locks a jar in `target/`; build without `clean` then.
- Spec `.kiro/specs/equivalence-checker`: **all tasks done**. Default tier in Docker 3 min 29 s (0 failures); thorough tier 31 min 52 s (0 counterexamples); samples verify in under 6 s each on one CPU.
  Run the whole build on Linux with `scripts\test-in-docker.ps1` (`-Thorough` for 100 tries; `--init` is needed so killed processes are reaped; image `seance-test`, Maven cache volume `seance-m2`; `docker rmi seance-test` to pick up a changed `Dockerfile.test`).
  `InputGenerator.generateAll` is the list version of `generate` (same parameter types otherwise). `JavaSession`'s watchdog is a per-run backstop; an idle child has no deadline. A GnuCOBOL compiler crash is INCONCLUSIVE.
  Property 2 (differential, random programs) has found four bugs; a new run can find more (see KIRO_NOTES).
  The production `Dockerfile` runs the JVM under `tini` for this reason.
- Spec `.kiro/specs/web-app`: tasks 1 to 14 done; task 15 done locally (live-host measurements pending
  deployment); task 16 (Haunt the Java) not started: it is gated on the live deployment and needs the
  user's go-ahead. Fast tests: 172 runtime + 1076 core + 259 web, 0 failures. Default tier in Docker:
  251 s. `docker build -t seance .` gives a 705 MB image; both smoke-test scripts pass against it.
  - The production image runs the JVM under `tini` (zombie reaping; the design had plain `exec java`).
  - Sample explanations in `samples/*.explain.json` were written by hand (no API key); regenerate
    them with `scripts/regenerate-explanations.*` when a key is available. Editing a sample `.cbl`
    makes its file stale (hash check): `SampleExplanationFilesTest` then fails until it is regenerated.
  - The rate limit (10 per minute per client) also applies to local measurements: more than 10
    verify calls a minute from one script get 429.
  - Web tests that start the app with `@SpringBootTest` set `seance.rate-limit-per-minute=10000`.
  - There is no `LICENSE` file yet (the README says so); the user has to choose a license.
  - Multi-line commands do not run reliably through the agent's PowerShell tool; put longer scripts in
    a `.ps1` file and run that.
- The "Verified against GnuCOBOL" table in `.kiro/steering/cobol-semantics.md` is filled in (GnuCOBOL
  3.2.0, 2026-12-03). Findings that the translator and runtime specs must follow:
  - DISPLAY of a numeric item **shows the decimal point** (`PIC 9(3)V99` = 12.5 → `012.50`); signed
    items always get `+` or `-`, zero included (`+000`). The old expectation `01250` was wrong.
  - Overflow without ON SIZE ERROR truncates high-order digits for every arithmetic verb.
  - Division by zero leaves the receiving field unchanged and the program carries on (exit 0).
  - ACCEPT: invalid text, an empty line or EOF stores zero (spaces for alphanumeric), overwriting VALUE.
  - Numeric literals DISPLAY exactly as written; `ZERO` → `0`, `SPACES` → one space.
- Re-check the table against the Docker image's GnuCOBOL once that image exists.

## Environment (this machine)
- JDK 21.0.10 at `C:\Program Files\Java\jdk-21.0.10`.
- Maven is **not on PATH**. A Maven 3.10.0 distribution is cached at
  `C:\Users\deves\.m2\wrapper\dists\apache-maven-3.10.0\dae9a06d\bin\mvn.cmd`; call it by full path.
  `-o` (offline) works once dependencies are downloaded. Use `-pl seance-core -am` with `-Dtest=...`
  (plus `-Dsurefire.failIfNoSpecifiedTests=false`) to run single test classes.
- **GnuCOBOL 3.2.0** is installed through MSYS2 (`mingw-w64-ucrt-x86_64-gnucobol`) at
  `C:\msys64\ucrt64\bin\cobc.exe`, which is on the user PATH. All six samples compile with it
  (`SampleCobcTest` passes, 512 tests, 0 skipped); the only `-Wall` warning is "AUTHOR is obsolete"
  in `simple-interest.cbl`, kept on purpose to exercise the ignorable-paragraph code.
- cobc needs these user environment variables (set), because the MSYS2 build has MSYS-style paths
  compiled in: `COB_CC=C:/msys64/ucrt64/bin/gcc.exe`,
  `COB_CONFIG_DIR=C:\msys64\ucrt64\share\gnucobol\config`,
  `COB_COPY_DIR=C:\msys64\ucrt64\share\gnucobol\copy`, `COB_LIBS=-LC:/msys64/ucrt64/lib -lcob`.
- An old MinGW gcc 6.3 in `C:\MinGW\bin` comes first on PATH, which is why `COB_CC` points at the
  MSYS2 gcc. If gcc ever fails with "cannot execute 'cc1'", check for a stray `GCC_EXEC_PREFIX`
  variable (a machine-level one from an old EGCS install caused this and was removed).
  Programs started before that change (including a Kiro session) keep the old environment until they
  are restarted: no `COB_*` variables and the stale `GCC_EXEC_PREFIX`.
- The folder is a Git repository with no commits yet (`git status` shows everything untracked).
- Docker Desktop 24.0.7 is installed; start it before `scripts\test-in-docker.ps1` or `docker build`.
- Node 22 is installed (useful for `node --check` on `app.js`; not part of the build).

## Code map (seance-core)
- `source/SourceNormalizer` → `lexer/Lexer` → `parser/Parser` (uses `DataDivisionParser`,
  `ProcedureParser`, `ExpressionParser`, `PicParser`, `TokenCursor`, `Keywords`) → `semantic/Validator`
  (uses `SymbolTable`). `parser/FrontEnd` chains the first three; `print/CobolPrinter` is the inverse.
- Test generators live in `src/test/java/dev/seance/core/gen/` (`ProgramArbitraries`,
  `PicArbitraries`, `TextArbitraries`). `ProgramArbitraries.program(seed)` is deterministic.

## Design decisions (beyond what the spec states)
- **Token has a 5th field `raw`**: the exact source characters, used for Statement_Text and for the
  end column of the EOF token. A 4-argument constructor sets `raw = text`.
- **EOF token position** is just after the last token, or line 1 / column 1 with no tokens.
- **PIC context in the lexer**: after `PIC`/`PICTURE` (and an optional `IS`) the next
  whitespace-delimited chunk is one WORD token (minus a trailing sentence period), so `9(3)V99` stays
  whole and edited symbols like `$ ,` reach `PicParser` and become `UnsupportedFeatureException`.
- **Blank lines** (shorter than 7 chars, or all-space code area) are dropped by `SourceNormalizer`.
- **Tabs** anywhere (sequence area, comment lines, past column 72) are a `ParseException`.
- **Signed literals**: `+`/`-` directly followed by a digit is a signed numeric literal. The printer
  therefore prints unary minus as `- X` with a space.
- **First error in source order across stages** (Req 19.6): `SourceNormalizer.normalizePartial` and
  `Lexer.tokenizePartial` return the first error instead of throwing; `FrontEnd` parses the good prefix
  and reports a parser error only if it lies before the held-back error and is not just the artificial
  end of the truncated token stream.
- **Exception boundary**: `FrontEnd.parse` and `Validator.validate` convert any non-Seance
  `RuntimeException`/`Error` to `ParseException` with the cause attached. `FrontEnd.parseUnguarded`
  and `Validator.validateUnguarded` (package-private; `ValidatorAccess` in tests) skip it so the
  robustness property still sees internal bugs.
- **Nesting limits** (keep the stack safe for any 50 KB input): parentheses 100 (spec), expression /
  condition recursion and tree depth 250, IF/PERFORM block nesting 100. All give `ParseException`.
- **AST positions**: statements carry `column`; `Identifier`, `NumberLiteral`, `StringLiteral`,
  `FigurativeOperand`, `RoundTarget`, `Paragraph`, `DataItem` carry line/column (0 = synthetic).
  Name fields (`Move.targets`, `Accept.target`, `Compute.target`, `PerformVarying.control`,
  `Perform.paragraph`) are `Identifier`s.
- **`Move.source` is a `DisplayOperand`**. **`Expression` also permits `StringLiteral` and
  `FigurativeOperand`** so conditions like `GRADE = 'A'` and `X = ZERO` fit; the Validator rejects
  alphanumeric operands in arithmetic. `ZERO` is allowed in arithmetic and compares with both kinds.
- **`A NOT > B` becomes `LE`** (and the other negated forms likewise), so every relational has one
  AST shape; the printer only prints `=  NOT =  >  <  >=  <=`.
- **WITH TEST BEFORE** is accepted only in the standard position (before UNTIL or VARYING), not
  between `BY` and `UNTIL` as the design EBNF shows, because GnuCOBOL uses the standard position.
- **Strictness beyond the spec** (all rejected, with messages): END-PERFORM while an inner IF is still
  open; level numbers 02–04; `ADD ... TO ... GIVING`; several GIVING/receiving fields where the subset
  has one; `GREATER THAN OR EQUAL TO`; qualified names (`OF`/`IN`); subscripts; `NEXT SENTENCE`;
  inline PERFORM without TIMES/UNTIL/VARYING; `COMPUTE ... EQUAL`.
- **Known limitations**: comment-entry paragraphs (AUTHOR etc.) are still lexed, so text such as
  `O'BRIEN` there is a lexer error. A `+` sign on a literal is not recorded, so `MOVE +5 TO alnum` is
  not rejected as a signed literal. The Validator does not check that a numeric VALUE fits its PIC or
  that an alphanumeric VALUE fits its length (GnuCOBOL may reject these; VERIFY).
- **Printer layout**: Area A (col 8) for headers, paragraphs and 01/77; statements at col 12, +3 per
  nesting level (capped); continuation lines +4; parentheses glued to their operands `(A + B)`. Each
  paragraph's statements form one sentence ending with a period.

## Gotchas
- Surefire includes `**/*Test.java` and `**/*Properties.java`. jqwik writes `.jqwik-database`
  (gitignored).
- Code past column 72 is silently dropped (COBOL rule). When writing test sources keep each code line
  at most 65 characters, or the tail (often `END-PERFORM` or a closing quote) disappears.
- `@CsvSource` treats `'` as its quote character; use `quoteCharacter = '"'` for COBOL literals.
- jqwik `Statistics.collect` must run on the jqwik thread (not inside `assertTimeoutPreemptively`).
- Tests find the repository root with `RepoPaths.root()`.
