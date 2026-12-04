---
inclusion: always
---

# Project structure

```
seance/
├── .kiro/                         # steering, specs, hooks. Committed; never gitignored.
├── pom.xml                        # parent POM (packaging pom), Java 21, dependency management
├── seance-runtime/                # tiny zero-dependency library used BY GENERATED Java
│   └── src/main/java/dev/seance/runtime/
│       ├── CobolNumeric.java      # PIC [S]9(i)[V9(d)] field: BigDecimal + digits/scale/signed; truncates on store
│       ├── CobolAlphanumeric.java # PIC X(n) field: fixed length, space-padded
│       ├── CobolIO.java           # display(...) and accept(...) on stdout/stdin
│       ├── CobolMath.java         # divide (38 digits, SizeError on zero), power, decimal literals, TIMES count
│       ├── SizeError.java         # unchecked exception for a zero divisor, caught at the statement
│       └── StopRun.java           # unchecked exception implementing STOP RUN
│       ├── BatchHarness.java, HarnessProtocol.java  # child JVM main + frame codec (java.* only); RunClassLoader, CappedOutputStream are package-private helpers
├── seance-core/                   # pure Java, no Spring
│   └── src/main/java/dev/seance/core/
│       ├── source/                # SourceNormalizer: fixed-format columns, comment lines
│       ├── lexer/                 # Token, TokenType, Lexer
│       ├── ast/                   # sealed interfaces + records: Program, DataItem, Paragraph, Statement, Expression, Condition
│       ├── parser/                # Parser (recursive descent)
│       ├── semantic/              # SymbolTable, Validator (unknown names, type misuse, unsupported features, recursive PERFORM)
│       ├── Seance.java, TranslationResult.java, TranslationException.java   # translate(String) facade, result record, error type
│       ├── translate/             # NameMapper, JavaNames, LocalScope, JavaEmitter, ExpressionEmitter, SourceWriter, MethodSplitter,
│       │                          # JavaCompilation, CompilationResult, CompilerDiagnostic
│       ├── verify/                # ProcessLauncher, BoundedCapture, VerificationContext, CobcLookup, CobcRunner, CobcStatus, CobolSession, ProcessRun, HarnessUnavailableException, JavaRunner, JavaSession, HarnessFrames, ProtocolException, InputGenerator (SchemaBuilder, SchemaEntry, InputSchema, LineValidity, NumericDomain, AlphanumericDomain), RunComparator, Verdicts, Shrinker, Verifier, CobolPreparer, JavaPreparer, EquivalenceChecker, VerificationReport (Verdict, ComparisonKind, RunComparison, FailureDetail, ShrunkFailure, Timings, RunRecord; RunRecords applies the size limits), VerifyOptions; OutcomeKind, RunOutcome, TestInput, Preparation, RunSession; JavaMutator (single-site mutants of generated Java: the mutation properties and Verifier.verifyMutant)
│       └── explain/               # ExplanationService interface, Explanation record, ExplanationRequest, ExplanationResult
│                                  # (sealed: Explained, Unavailable, DailyLimitReached), NoOpExplanationService
├── seance-web/                    # Spring Boot application
│   └── src/main/
│       ├── java/dev/seance/web/   # SeanceApplication; api/ (controllers, DTOs, RequestReader, ApiExceptionHandler, ErrorBodyController, ErrorResponses);
│       │                          # service/ (SourceGuard, SourceLog, Hashes, Redactor, SampleCatalog, VerifyService, ReportMapper, ExplainService, ExplanationCache, HauntService);
│       │                          # config/ (SeanceSettings, CoreConfig, LlmConfig, WebConfig); guard/ (SecurityHeadersFilter, RateLimitFilter, RateLimiter,
│       │                          # ClientIpResolver, BodySizeLimitFilter); llm/ (OpenRouterClient, PromptBuilder, ExplanationParser, ExplanationLimits,
│       │                          # ModelList, DailyCap, CappedBodyHandler, RegenerateExplanations)
│       └── resources/
│           ├── static/            # index.html, app.js, styles.css, favicon.svg
│           └── application.yml
├── samples/                       # demo programs: <name>.cbl (fixed format) + <name>.md (title + one-line description) + <name>.explain.json (stored explanation)
├── verification/                  # GnuCOBOL probes: <probe>.cbl + optional .in + recorded .expected; README.md lists them
├── scripts/                       # cobc-run.sh/.ps1 (compile+run one .cbl in the dev image), run-probes.sh/.ps1,
│                                  # test-in-docker.sh/.ps1 (full build in the test image), docker/test-build.sh (runs inside it),
│                                  # smoke-test.sh/.ps1 <base-url> (checks a running instance), regenerate-explanations.sh/.ps1
├── deploy/                        # docker-compose.yml (seance + caddy), Caddyfile, .env.example (.env is gitignored)
├── docs/                          # DEPLOY.md (VPS deployment guide and measurements), UI-CHECKLIST.md (manual UI checks)
├── Dockerfile.dev                 # dev image: eclipse-temurin:21-jdk + gnucobol3, used by scripts/
├── Dockerfile.test                # test image: the dev image plus Maven, used by scripts/test-in-docker.*
├── Dockerfile                     # production image: Maven build stage, then eclipse-temurin:21-jdk + gnucobol3, non-root, tini
├── README.md
├── KIRO_NOTES.md                  # running log of Kiro usage and bugs caught, for the submission write-up
└── LICENSE                        # MIT
```

## Dependency direction
`seance-web` → `seance-core` → (`seance-runtime` at test scope only). `seance-runtime` depends on nothing. Never add a dependency in the reverse direction.

## Test helpers (seance-core, test scope)
- `dev.seance.core.Tier` (default or thorough tier from `seance.thorough`), `@TieredTries` and `TieredTriesHook` (set a jqwik property's tries per tier; use instead of `@Property(tries = ...)`).
- `dev.seance.core.verify`: `ChildMain` (a tiny child JVM program), `VerifySupport` (runtime entry, a COBOL program compiled once, checkers).
- **Core_Test_Jar**: `seance-core` publishes its test classes as a `test-jar` (`maven-jar-plugin`, goal `test-jar`). `seance-web` uses it at test scope for `Tier`, `TieredTries`, `TieredTriesHook`, `CobcAvailability`, `RepoPaths`, `SampleFiles`, `ProgramArbitraries`, and `TextArbitraries`; the helpers are not copied. Building `seance-web` alone therefore needs `-am` or a prior `mvn install`.

## Test helpers (seance-web, test scope)
- `dev.seance.web.TestApp`: the real app on a random port for jqwik properties (`SpringApplicationBuilder`; settings as `--name=value` arguments; `post`/`get` over `java.net.http`).
- `guard/CobcStandIn` (a POSIX shell script named `cobc` that logs every call and fails every compile; skips on Windows), `StandInCobcConfig`, `SkipOnWindowsHook`.
- `llm/FakeOpenRouter` (a `com.sun.net.httpserver.HttpServer` on 127.0.0.1), `FakeOpenRouterConfig`; `service/FakeExplanationConfig`. No test contacts an external host.

## Pipeline
```
COBOL text → SourceNormalizer → Lexer → Parser → AST → Validator → JavaEmitter → Java source
Java source → JavaCompiler (in-process) → JavaRunner (child JVM) ─┐
COBOL text  → CobcRunner (cobc -x, then run binary as child) ─────┴→ EquivalenceChecker → VerificationReport
```
`InputGenerator` produces the stdin lines for each run (one line per ACCEPT, in program order), derived from the PIC clauses of the ACCEPT targets.

## Locating the runtime jar
`JavaRunner` takes the runtime classpath entry (a jar or a classes directory) as a `Path`:
- In production: from `SEANCE_RUNTIME_JAR` (`/opt/seance/seance-runtime.jar` in Docker).
- In tests: `Path.of(CobolNumeric.class.getProtectionDomain().getCodeSource().getLocation().toURI())`.

## HTTP API (`seance-web`)
Every error (status 400 or above) is `{ error, line, column }` (line and column 0 unless the error is a `SeanceException`). Every POST takes `application/json`; bodies over 128 KB give 413, a `source` over 50 KB (UTF-8) gives 413.
- `POST /api/translate` `{ source }` → `{ java, className, warnings[], names{ cobolName: javaName } }` (`names` in name-map order)
- `POST /api/verify` `{ source, runs? (1–200, default 100), seed? (decimal string) }` → `{ passed, verdict, message, runsRequested, runs, runsMatched, runsMismatched, runsInconclusive, seed (string), cobcVersion, timings{…Millis}, failures[{ run, input[], expected, actual, expectedKind, actualKind, firstDifferenceLine }], shrunk{ …failure fields, candidatesTried, candidatesAccepted, budgetExhausted } | null, diagnostics, runRecords[{ index, inputLines[], outcome, comparison, detailsOmitted, cobolKind?, javaKind?, cobolOutput?, javaOutput?, truncated?, firstDifferenceLine?, cobolMillis?, javaMillis? }] }` (one record per executed run; schema in the README); `passed`, `runs` and `failures` keep their original meaning. BUSY → 429 with `Retry-After: 5`.
- `POST /api/explain` `{ source }` → `{ status: "OK"|"UNAVAILABLE"|"DAILY_LIMIT", message, origin: "sample"|"cache"|"model"|"none", summary, paragraphs[{ name, explanation }], nameSuggestions{} }` (stored sample explanation first, then the 256-entry cache, then one model call shared by identical concurrent requests)
- `GET /api/samples` → `[{ id, title, description }]` sorted by id; `GET /api/samples/{id}` → `{ id, source }` (id must match `[a-z0-9]+(-[a-z0-9]+)*`, else 404)
- `POST /api/haunt` `{ source, runs?, seed? }` → the verify shape plus `mutation{ operator, line, original, mutated }`: the server translates `source`, picks one mutant of its own translation with the seed, and verifies it. Any other field (`java`, `mutant`, …, even null) gives 400; no mutation site gives 422; counted with `/api/verify` by the rate limiter. Java never comes from the client.
- `GET /api/health` → `{ status: "UP", cobcAvailable, cobcVersion }` (from `CobcRunner.status()`; never compiles)
- `GET /download/seance-runtime.jar` → the jar at `SEANCE_RUNTIME_JAR` as an attachment (`application/java-archive`, `Cache-Control: max-age=3600, public`, `Last-Modified`); 404 Error_Body when missing; outside `/api/*`, so not rate limited (`DownloadController`)

Translate, verify, and explain are separate calls so a slow LLM never blocks translation.

## Naming
- Packages lowercase; classes PascalCase.
- Unit tests `<ClassName>Test`; property tests `<ClassName>Properties`.
- Sample files kebab-case: `loan-emi.cbl`, `loan-emi.md`.
- One spec per module-sized feature in `.kiro/specs/`: `cobol-parser`, `java-translator`, `equivalence-checker`, `web-app`.
