# Requirements Document

## Introduction

This spec covers the Séance web application and its deployment: the `seance-web` Spring Boot module (HTTP API, LLM explanations, static UI), the production `Dockerfile`, the `deploy/` folder (Docker Compose with Caddy), the smoke-test scripts, `README.md`, and `docs/DEPLOY.md`. It is the last spec before the Kiroween submission.

The `cobol-parser`, `java-translator`, and `equivalence-checker` specs are complete. The web app wraps the existing facades:

- `Seance.translate(String)` returns a `TranslationResult(javaSource, className, nameMap, warnings)` or throws a `SeanceException` subtype (`ParseException`, `UnsupportedFeatureException`, `TranslationException`).
- `Seance.verify(String, VerifyOptions)` (through `Verifier`) returns a `VerificationReport(verdict, message, runsRequested, runsExecuted, runsMatched, runsMismatched, runsInconclusive, seed, cobcVersion, timings, failures, shrunk, diagnostics)` with `Verdict` one of `PASSED`, `FAILED`, `INCONCLUSIVE`, `UNAVAILABLE`, `BUSY`.
- `Verifier.defaultCobc().status()` returns the cached `CobcStatus` (availability and `Cobc_Version`).

The steering documents in `.kiro/steering/` (`product.md`, `tech.md`, `structure.md`, `cobol-semantics.md`) are binding. The tasks phase keeps the work to about 16 tasks, ordered so that a deployable app exists early: API, production image, deployment, minimal UI, verify panel, line linking, LLM service, theme and accessibility, security headers and rate limits, README, end-to-end test, Could items, and the project records.

### Findings from reading the core

1. **Validation before cobc already holds.** `Verifier.verify` checks the 50 KB limit, then calls `Seance.translate` (which runs `FrontEnd.parse` and `Validator.validate`), and only after that calls `CobcRunner.status()` or `CobcRunner.prepare`. `CALL` is in `Keywords.UNSUPPORTED_VERBS`, so `CALL "SYSTEM"` is rejected before cobc. This spec adds tests that lock the guarantee in (Requirement 4 and Requirement 31); no core change is expected.
2. **The `explain` package does not exist yet.** `structure.md` places `ExplanationService`, `Explanation`, and `NoOpExplanationService` in `seance-core` (`dev.seance.core.explain`). This spec adds that package as new code; it does not modify existing core code.
3. **Temporary directories.** `VerificationContext` and `JavaCompilation` create their directories with `Files.createTempDirectory`, so the Work_Dir can be set through `-Djava.io.tmpdir` without a core change. `CobcRunner` already sets `TMPDIR`, `TMP`, and `TEMP` to its compile directory, and `JavaSession` starts Java children with `-Djava.io.tmpdir` set to their working directory.
4. **Seed precision.** `VerificationReport.seed` is a Java `long`. JavaScript numbers lose precision above 2^53, so the API sends the Seed as a decimal string (Requirement 3).

### Conflicts between the brief and the steering documents

These are flagged for review. The criteria below follow the proposed resolution; each can be changed.

1. **Unavailable text.** `tech.md` says `NoOpExplanationService` returns "Explanations unavailable"; the brief says "Explanation unavailable". Proposed: use "Explanation unavailable" and "Explanation unavailable (daily limit reached)", and update the wording in `tech.md` in the LLM task.
2. **No API key.** `tech.md` says to wire in `NoOpExplanationService` when `SEANCE_LLM_API_KEY` is missing. The brief serves pre-generated Sample_Explanations first. Proposed: Sample_Explanations are always checked first, then the Explanation_Cache; `NoOpExplanationService` is used only for the model call when the key is missing (Requirement 15). `tech.md` gets a one-line clarification in the LLM task.
3. **Number of runs.** `product.md` requires every Bundled_Sample to pass with at least 100 generated inputs and verify in under 30 s; the brief targets 50 runs in under 30 s and a UI default of 50. Proposed: the UI default is 50; the API default (when `runs` is omitted) stays at `VerifyOptions.DEFAULT_RUNS` (100); the End_To_End_Test verifies every Bundled_Sample with 100 runs (meeting `product.md`); the 30 s performance target is measured at 50 runs (the brief) and the 100-run time is recorded alongside it.
4. **Verify response shape.** `structure.md` defines `{ passed, runs, failures[{ input, expected, actual }] }`. The brief needs the verdict, Seed, Cobc_Version, timings, and the shrunk counterexample. Proposed: the response is a superset that keeps the three `structure.md` fields with their meaning, and `structure.md` is updated in the API task.
5. **Explain response shape.** `structure.md` defines `{ summary, paragraphs[], nameSuggestions{} }`. Proposed: a superset that adds `status`, `message`, and `origin` so the UI can show the unavailable text and the source of the explanation.
6. **New env vars.** The brief lists five variables for `.env.example`. This spec adds `SEANCE_WORK_DIR` (from the brief's Dockerfile section) and proposes `SEANCE_RATE_LIMIT_PER_MINUTE` (default 10). Both go into `.env.example` and the README.
7. **Test-scope dependency.** The End_To_End_Test needs the `seance-runtime` jar location (`structure.md`, "Locating the runtime jar", test form). Proposed: `seance-web` gets `seance-runtime` at test scope. This adds no reverse dependency. **Resolved (design review):** in addition, `seance-web` depends on the Core_Test_Jar at test scope (decision 14).

### Decisions for review

Decisions 12 and 14 to 18 were settled by the user after the design review and are marked **Resolved**. The other decisions stand as proposed unless the user changes them.

1. **Request validation errors** (missing `source`, `runs` outside 1 to 200, a malformed Seed, malformed JSON) return HTTP 400 with the Error_Body, `line` and `column` set to 0.
2. **Source_Limit applies to all three POST endpoints** (`tech.md`: "Reject source larger than 50 KB"), checked in the API before any core call, so it returns 413 and never the `ParseException` that `Verifier` throws for oversize source.
3. **Client_IP** is the right-most `X-Forwarded-For` entry, used only when the direct peer is a loopback or private (RFC 1918, RFC 4193) address. Caddy replaces untrusted incoming `X-Forwarded-For` values by default, so the right-most entry is the address Caddy saw.
4. **Rate limit**: 10 requests per minute per Client_IP for each of `/api/verify` and `/api/explain`, counted separately, every request counted (cache hits included). Configurable with `SEANCE_RATE_LIMIT_PER_MINUTE`.
5. **A 429 from OpenRouter** counts towards the Daily_Cap and is not retried. There is no extra cooldown.
6. **Failed explanations are not cached**, so a later request can try again while quota remains.
7. **Sample_Explanation match** uses the SHA-256 of the source with CRLF normalized to LF, stored in the file as `sourceSha256`, so a stale file is detected. The Explanation_Cache uses the SHA-256 of the exact source text.
8. **Size limits for the model**: a prompt over 120,000 characters is not sent (Explanation unavailable); a model response body over 256 KB is discarded.
9. **First sample preloaded.** On page load the UI loads the first Bundled_Sample into the Cobol_Editor so a judge can press Summon at once.
10. **Docker log rotation** (`max-size: 10m`, `max-file: 3`) for both Compose services, to keep the VPS disk from filling. This goes beyond the brief and can be dropped.
11. **Production image build skips tests** (`-DskipTests`); tests run with `mvn -q clean verify` and `scripts/test-in-docker`.
12. **Cobc seam for the security tests. Resolved (design review): approved.** `CobcRunner` is `final` and its `prepare` method is package-private, so the web module cannot subclass it. The public constructors `Verifier(Path, CobcRunner)` and `CobcRunner(String lookupPath)` allow a Cobc_Stand_In without a core change: a fake `cobc` executable on a temporary `PATH` that appends the arguments of every invocation to a Cobc_Call_Log file. On Windows such a fake would need a `cobc.exe`, so these tests skip themselves there (JUnit assumption). They run in the **Default_Tier** of `scripts/test-in-docker`, not only in the Thorough_Tier (Requirement 4, Requirement 31).
13. **Thread budget.** `pids_limit: 256` counts threads. The Tomcat thread pool is capped (Requirement 23) so the server JVM, two concurrent verifications, and their child processes fit under the limit.
14. **Core test-jar. Resolved (design review): approved.** `seance-core` publishes its test classes as the Core_Test_Jar, and `seance-web` depends on it at test scope, so the web tests reuse `Tier`, `TieredTries`, `TieredTriesHook`, and the Program_Generators. Building `seance-web` on its own then needs the reactor (`mvn -pl seance-web -am ...`) or a prior `mvn install`; `README.md` and `tech.md` document this (Requirement 1, Requirement 29, Requirement 34).
15. **Properties over HTTP. Resolved (design review): approved.** The jqwik properties of Requirement 31 that exercise the API run against one Test_App per test class, started on a random port with the LLM faked, and send real HTTP requests. Default_Tier tries stay low enough to fit the default-tier budget of about 5 minutes in `tech.md`; the Thorough_Tier runs 100 tries (Requirement 31, criterion 8).
16. **Single-flight explanations. Resolved (design review): keep.** Concurrent `/api/explain` requests for the same source share one Explanation_Service call (Requirement 15, criteria 9 and 10).
17. **Favicon and temperature. Resolved (design review): keep.** The UI ships an original candle favicon in SVG with no third-party assets (Requirement 22, criterion 8). Model requests set `temperature` to 0.2 (Requirement 12, criterion 8).
18. **Haunt the Java. Resolved (design review): keep, as the last implementation item.** It is built only after every other requirement is deployed and working on the live URL. Hard constraint: the haunt endpoint never accepts Java source from the client. The request carries only the COBOL source, the run count, and a Seed that selects the mutation; the server translates, mutates, and verifies (Requirement 33).

### Out of scope

- Any change to the Supported_Subset, the translator output, or verification semantics, other than bug fixes that this spec uncovers (Requirement 1).
- Using LLM name suggestions in translation (they are display-only in v1).
- Authentication, user accounts, persistence across restarts (the caches, Daily_Cap counter, and rate-limit counters are in memory).
- CI/CD pipelines, multiple replicas, and a CDN.
- Could items from `product.md` (flow diagram, MCP server). The only Could item in this spec is "Haunt the Java" (Requirement 33).

## Glossary

- **Supported_Subset**, **Unsupported_Construct**, **SeanceException**, **ParseException**, **UnsupportedFeatureException**, **Front_End**, **Validator**, **Sample_Program**, **Cobc**, **Repository**: as defined in the `cobol-parser` requirements.
- **TranslationException**, **Translator**, **Translation_Result**, **Generated_Program**, **Runtime**, **Dev_Image**: as defined in the `java-translator` requirements.
- **Verifier**, **Verify_Options**, **Seed**, **Cobc_Runner**, **Cobc_Version**, **Runtime_Entry**, **Child_Process**, **Run**, **Test_Input**, **Outcome_Kind**, **Verification_Report**, **Verdict**, **Shrinker**, **Concurrency_Limit**, **Program_Generators**, **Default_Tier**, **Thorough_Tier**: as defined in the `equivalence-checker` requirements.
- **Cobc_Stand_In**: A fake `cobc` executable placed on a temporary `PATH` and given to `new CobcRunner(String)`, so that the Verifier behind the API uses it. It compiles nothing and appends the arguments of every invocation to the Cobc_Call_Log.
- **Cobc_Call_Log**: The file to which the Cobc_Stand_In appends one line holding the arguments of each invocation. An empty or missing file means zero invocations.
- **Core_Test_Jar**: The test-jar artifact (`<type>test-jar</type>`) that `seance-core` publishes from its test classes, holding `Tier`, `TieredTries`, `TieredTriesHook`, the Program_Generators, and the other shared test helpers.
- **Test_App**: The real Web_App started once per test class on a random port with the LLM faked (the Fake_OpenRouter or a fake Explanation_Service in place of OpenRouter), and exercised over real HTTP. jqwik property classes start the Test_App with `SpringApplicationBuilder` in a jqwik `@BeforeContainer` method and stop it in `@AfterContainer`, because jqwik does not run Spring's JUnit extension; plain JUnit tests such as the End_To_End_Test may use `@SpringBootTest(webEnvironment = RANDOM_PORT)`.
- **Haunt_Request**: The JSON body of `POST /api/haunt`: `{ "source": string, "runs"?: integer, "seed"?: string }`.
- **Mutant**: The Generated_Program after one single-site mutation by the mutator moved from the `JavaMutator` test helper to main code.
- **Web_App**: The `seance-web` Spring Boot application, including its HTTP API, its Explanation_Service implementation, and the static UI files it serves.
- **API**: The HTTP endpoints of the Web_App under `/api/`.
- **Error_Body**: The JSON object `{ "error": string, "line": integer, "column": integer }` returned by the API for every error response. `line` and `column` are 1-based positions in the COBOL source for a SeanceException, and 0 otherwise.
- **Source_Limit**: 51,200 bytes (50 KB) of the `source` value encoded as UTF-8, the limit from `tech.md`.
- **Bundled_Sample**: A COBOL program in the `samples/` folder (`<name>.cbl` with `<name>.md`), packaged into the Web_App jar. Its Sample_Id is `<name>`.
- **Sample_Id**: The kebab-case base name of a Bundled_Sample file.
- **Client_IP**: The client address that the Rate_Limiter uses, determined as described in Requirement 9.
- **Rate_Limiter**: The in-memory per-Client_IP request counter of the Web_App for `/api/verify` and `/api/explain`.
- **Explanation**: The record in `dev.seance.core.explain` holding a summary, a list of paragraph explanations (`name`, `explanation`), and a map of name suggestions (COBOL name to suggested Java name).
- **Explanation_Service**: The provider-agnostic interface in `dev.seance.core.explain` that produces an Explanation result from the COBOL source, the Generated_Program, and the name map.
- **NoOp_Explanation_Service**: The Explanation_Service implementation in `dev.seance.core.explain` that always returns the result "Explanation unavailable".
- **OpenRouter_Client**: The Explanation_Service implementation in `dev.seance.web.llm` that calls `POST https://openrouter.ai/api/v1/chat/completions` with `java.net.http.HttpClient`.
- **Explanation_Parser**: The component in `dev.seance.web.llm` that turns the text of a model response into a valid Explanation or the result "unavailable".
- **Explanation_Limits**: The field limits that every Explanation returned by the Web_App satisfies: `summary` 1 to 2,000 characters; at most 100 paragraph entries, each `name` at most 64 characters and `explanation` at most 1,000 characters; at most 200 name suggestions, each key and value at most 64 characters.
- **Explanation_Cache**: The in-memory LRU cache of the Web_App holding at most 256 Explanations, keyed by the SHA-256 of the exact source text.
- **Sample_Explanation**: A pre-generated Explanation committed as `samples/<name>.explain.json`, with the field `sourceSha256` holding the SHA-256 of the Bundled_Sample source after CRLF is replaced by LF.
- **Daily_Cap**: The maximum number of requests the OpenRouter_Client sends per UTC day, from `SEANCE_LLM_DAILY_CAP` (default 40). The counter resets at 00:00 UTC.
- **Free_Model_Id**: An OpenRouter model ID that ends with `:free`.
- **Model_List**: The primary model from `SEANCE_LLM_MODEL` (default `nvidia/nemotron-3-ultra-550b-a55b:free`) followed by the comma-separated fallback models from `SEANCE_LLM_FALLBACK_MODELS` (default `google/gemma-4-31b-it:free`).
- **Regeneration_Script**: The developer scripts `scripts/regenerate-explanations.sh` and `scripts/regenerate-explanations.ps1` that rewrite the Sample_Explanations.
- **UI**: The static `index.html`, `app.js`, and `styles.css` (plus optional files in `static/vendor/`) served by the Web_App.
- **Cobol_Editor**: The UI textarea for COBOL source, with a line-number gutter.
- **Java_View**: The read-only, syntax-highlighted UI panel that shows the Generated_Program.
- **Line_Marker**: A Java comment of the form `// L<n>: <statement>` emitted by the Translator before each translated statement.
- **Linked_Lines**: The Java lines from a Line_Marker for COBOL line `n` up to, but not including, the next Line_Marker or the end of the enclosing method; these Java lines are linked to COBOL line `n`.
- **Verification_Panel**: The UI panel with the run-count selector, the Verify button, and the verification results.
- **Explanation_Panel**: The UI panel that shows an Explanation, labelled "AI-generated".
- **Production_Image**: The Docker image built from the `Dockerfile` at the Repository root.
- **Work_Dir**: The directory for verification temporary files, from `SEANCE_WORK_DIR` (default `/tmp/seance`).
- **Compose_Stack**: The services defined in `deploy/docker-compose.yml`: `seance` and `caddy`.
- **Caddy_Proxy**: The `caddy` service configured by `deploy/Caddyfile`.
- **Target_Host**: A Hostinger KVM 2 VPS (2 vCPU, 8 GB RAM, Ubuntu) running the Compose_Stack.
- **Smoke_Test**: The scripts `scripts/smoke-test.sh` and `scripts/smoke-test.ps1`, which take a base URL argument.
- **End_To_End_Test**: A `@SpringBootTest` on a random port that exercises every Bundled_Sample through the API with a fake OpenRouter.
- **Fake_OpenRouter**: A local `com.sun.net.httpserver.HttpServer` used in tests in place of OpenRouter.
- **Fast_Test_Command**: `mvn test -DexcludedGroups=cobc`, from `tech.md`.

## Requirements

### Requirement 1: Scope of changes to existing modules

**User Story:** As the maintainer, I want the web app to wrap the finished core without reshaping it, so that the verified translator and checker stay trustworthy.

#### Acceptance Criteria

1. THE Web_App SHALL obtain translations only through `Seance.translate` and verification reports only through the Verifier.
2. WHEN this spec uncovers a bug in `seance-core` or `seance-runtime`, THE maintainer SHALL add a regression test that fails before the fix, fix the bug, and add a one-line entry describing the bug to `KIRO_NOTES.md`.
3. THE Repository SHALL contain the Explanation_Service interface, the Explanation record, and the NoOp_Explanation_Service in the package `dev.seance.core.explain`, with no dependency on Spring.
4. THE `seance-web` module SHALL depend on `seance-core` at compile scope and on `seance-runtime` and the Core_Test_Jar at test scope only, and SHALL add no dependency outside the list allowed by `tech.md`.
5. THE `seance-core` module SHALL publish the Core_Test_Jar as part of its build.
6. WHEN a developer builds `seance-web` with `mvn -pl seance-web -am` and no prior `mvn install`, THE build SHALL resolve the Core_Test_Jar from the reactor and complete.

### Requirement 2: Translate endpoint

**User Story:** As a developer, I want to send COBOL and receive Java, so that I can read the translation next to the original.

#### Acceptance Criteria

1. WHEN the API receives `POST /api/translate` with a JSON body `{ "source": string }` whose source is within the Source_Limit and is accepted by the Translator, THE API SHALL respond with HTTP 200 and the JSON object `{ "java", "className", "warnings", "names" }` holding the `javaSource`, `className`, `warnings`, and `nameMap` of the Translation_Result, with `names` in the order of the `nameMap`.
2. IF the Translator throws a SeanceException for the source, THEN THE API SHALL respond with HTTP 422 and an Error_Body holding the exception message, line, and column.
3. IF the source is larger than the Source_Limit, THEN THE API SHALL respond with HTTP 413 and an Error_Body whose `error` states the 50 KB limit and the received size in bytes, without calling the Translator.
4. IF the request body is not valid JSON or has no string `source` field, THEN THE API SHALL respond with HTTP 400 and an Error_Body.
5. THE API SHALL return, for every source accepted by the Translator, a `java` value equal to the `javaSource` that `Seance.translate` returns for the same source.

### Requirement 3: Verify endpoint

**User Story:** As a modernization engineer, I want to verify a translation against GnuCOBOL from the browser, so that I can trust the generated Java.

#### Acceptance Criteria

1. WHEN the API receives `POST /api/verify` with a JSON body `{ "source": string, "runs"?: integer, "seed"?: string }` and the Verifier returns a Verification_Report whose Verdict is PASSED, FAILED, INCONCLUSIVE, or UNAVAILABLE, THE API SHALL respond with HTTP 200 and a JSON object holding `passed` (true exactly when the Verdict is PASSED), `verdict`, `message`, `runsRequested`, `runs` (the runs executed), `runsMatched`, `runsMismatched`, `runsInconclusive`, `seed` (a decimal string), `cobcVersion` (a string or null), `timings`, `failures`, `shrunk` (an object or null), and `diagnostics` (a string or null).
2. THE API SHALL represent each entry of `failures` and the `shrunk` failure with the fields `run`, `input` (list of lines), `expected`, `actual`, `expectedKind`, `actualKind`, and `firstDifferenceLine` (integer or null), and the `shrunk` object additionally with `candidatesTried`, `candidatesAccepted`, and `budgetExhausted`.
3. WHERE the request omits `runs`, THE API SHALL use `VerifyOptions.DEFAULT_RUNS` runs.
4. WHERE the request contains `seed`, THE API SHALL pass that Seed to the Verifier, so that the same source, runs, and Seed reproduce the same Test_Inputs.
5. IF `runs` is not an integer from 1 to 200, or `seed` is not the decimal string of a signed 64-bit integer, THEN THE API SHALL respond with HTTP 400 and an Error_Body naming the invalid field and the allowed range.
6. IF the Verifier throws a SeanceException, THEN THE API SHALL respond with HTTP 422 and an Error_Body holding the exception message, line, and column.
7. IF the source is larger than the Source_Limit, THEN THE API SHALL respond with HTTP 413 and an Error_Body, without calling the Verifier.
8. IF the Verifier returns the Verdict BUSY, THEN THE API SHALL respond with HTTP 429, a `Retry-After: 5` header, and an Error_Body whose `error` asks the user to try again in a few seconds.

### Requirement 4: Validation before any cobc invocation

**User Story:** As the operator of a public server, I want only validated programs to reach GnuCOBOL, so that a COBOL `CALL "SYSTEM"` cannot run shell commands on my host.

#### Acceptance Criteria

1. WHEN the API receives `POST /api/verify`, THE Web_App SHALL complete the Source_Limit check, normalization, parsing, and validation of the source before any Cobc_Runner method that starts a Child_Process is called.
2. IF the source contains a statement outside the Supported_Subset (including `CALL "SYSTEM" USING ...`, `CALL`, `EVALUATE`, `GO TO`, `STRING`, or file I/O statements), THEN THE API SHALL respond with HTTP 422 and an Error_Body naming the construct and its line, and THE Cobc_Runner SHALL start no Child_Process for that request.
3. THE Repository SHALL contain an API-level test that sends programs containing `CALL "SYSTEM"` and other Unsupported_Constructs to `/api/verify`, asserts HTTP 422, and asserts that the Cobc_Call_Log records zero invocations.
4. IF the core is found to invoke Cobc before validation completes, THEN THE maintainer SHALL fix the ordering in `seance-core` with a regression test, following Requirement 1, criterion 2.
5. THE Repository SHALL contain an API-level test that sends a program accepted by the Validator to `/api/verify` and asserts that the Cobc_Call_Log records at least one invocation, so that the guard tests are known to observe Cobc calls.
6. WHEN `scripts/test-in-docker` runs in the Default_Tier, THE build SHALL run the tests of criteria 3 and 5 and the property of Requirement 31, criterion 2.
7. IF the Cobc_Stand_In cannot run on the host operating system (Windows), THEN THE tests of criteria 3 and 5 and the property of Requirement 31, criterion 2 SHALL skip themselves through a JUnit assumption.

### Requirement 5: Explain endpoint

**User Story:** As a developer who cannot read COBOL, I want a plain-English explanation of a program, so that I understand what it does.

#### Acceptance Criteria

1. WHEN the API receives `POST /api/explain` with a JSON body `{ "source": string }` whose source is accepted by the Translator, THE API SHALL respond with HTTP 200 and the JSON object `{ "status", "message", "origin", "summary", "paragraphs", "nameSuggestions" }`.
2. WHEN an Explanation is available, THE API SHALL set `status` to `"OK"`, `origin` to `"sample"`, `"cache"`, or `"model"` according to where the Explanation came from, and `summary`, `paragraphs` (list of `{ name, explanation }`), and `nameSuggestions` (object) from the Explanation.
3. WHEN no Explanation is available, THE API SHALL set `status` to `"UNAVAILABLE"` or `"DAILY_LIMIT"`, `origin` to `"none"`, `message` to "Explanation unavailable" or "Explanation unavailable (daily limit reached)" respectively, `summary` to the empty string, `paragraphs` to an empty list, and `nameSuggestions` to an empty object.
4. THE API SHALL translate the source with the Translator and pass the source, the Generated_Program, and the name map to the Explanation_Service.
5. IF the Translator throws a SeanceException for the source, THEN THE API SHALL respond with HTTP 422 and an Error_Body, without calling the Explanation_Service.
6. IF the source is larger than the Source_Limit, THEN THE API SHALL respond with HTTP 413 and an Error_Body, without calling the Translator.
7. WHILE the OpenRouter_Client is waiting for a model response, THE Web_App SHALL continue to serve `/api/translate` and `/api/verify` requests.

### Requirement 6: Samples endpoints

**User Story:** As a hackathon judge, I want ready-made COBOL programs, so that I can try Séance in seconds.

#### Acceptance Criteria

1. WHEN the API receives `GET /api/samples`, THE API SHALL respond with HTTP 200 and a JSON list of `{ "id", "title", "description" }` for every Bundled_Sample, sorted by Sample_Id, with `title` and `description` taken from `<name>.md`.
2. WHEN the API receives `GET /api/samples/{id}` for an existing Sample_Id, THE API SHALL respond with HTTP 200 and `{ "id", "source" }` holding the content of `<name>.cbl`.
3. IF `GET /api/samples/{id}` names no Bundled_Sample, or the id does not match `[a-z0-9]+(-[a-z0-9]+)*`, THEN THE API SHALL respond with HTTP 404 and an Error_Body.
4. THE Web_App SHALL read Bundled_Samples and Sample_Explanations from its own jar, so that the samples are available without the Repository checkout and without network access.

### Requirement 7: Health endpoint

**User Story:** As the operator, I want a health endpoint, so that Docker and the smoke test can tell whether the app and GnuCOBOL are working.

#### Acceptance Criteria

1. WHEN the API receives `GET /api/health`, THE API SHALL respond with HTTP 200 and `{ "status": "UP", "cobcAvailable": boolean, "cobcVersion": string or null }` taken from `Verifier.defaultCobc().status()`.
2. WHEN Cobc is not available, THE API SHALL report `cobcAvailable` false and `cobcVersion` null while still responding with HTTP 200.
3. THE API SHALL answer `GET /api/health` without compiling or running any COBOL program.

### Requirement 8: Error handling

**User Story:** As a user, I want plain and specific error messages, so that I know what to fix; as the operator, I want internals kept private.

#### Acceptance Criteria

1. THE API SHALL use the Error_Body for every response with a status code of 400 or above, including 404, 405, 413, 415, 422, 429, and 500.
2. IF an exception other than a SeanceException reaches the API, THEN THE API SHALL respond with HTTP 500 and an Error_Body whose `error` is "Something went wrong on our side. Please try again." and SHALL log the exception with its stack trace through SLF4J.
3. THE API SHALL exclude stack traces, exception class names, file system paths, and environment values from every response body.
4. IF a request body is larger than 128 KB, THEN THE Web_App SHALL respond with HTTP 413 and an Error_Body without reading the rest of the body into memory.
5. THE Web_App SHALL log the SHA-256 and byte length of a submitted source instead of the source text, and SHALL exclude `SEANCE_LLM_API_KEY` from every log line.

### Requirement 9: Rate limits and client address

**User Story:** As the operator of a small VPS, I want per-client limits on the expensive endpoints, so that one visitor cannot exhaust CPU or LLM quota.

#### Acceptance Criteria

1. WHEN a Client_IP has sent the configured limit (`SEANCE_RATE_LIMIT_PER_MINUTE`, default 10) of requests to `/api/verify` within the last 60 seconds, THE Rate_Limiter SHALL reject further `/api/verify` requests from that Client_IP with HTTP 429, a `Retry-After` header holding the seconds until a request is allowed again, and an Error_Body.
2. WHEN a Client_IP has sent the configured limit of requests to `/api/explain` within the last 60 seconds, THE Rate_Limiter SHALL reject further `/api/explain` requests from that Client_IP in the same way, counting `/api/explain` separately from `/api/verify`.
3. WHEN the direct peer address of a request is a loopback or private address (RFC 1918 IPv4 or RFC 4193 IPv6) and the request has an `X-Forwarded-For` header, THE Web_App SHALL use the right-most valid IP address in that header as the Client_IP.
4. IF the direct peer address is a public address, or the `X-Forwarded-For` header is missing or holds no valid IP address, THEN THE Web_App SHALL use the direct peer address as the Client_IP.
5. THE Rate_Limiter SHALL hold counters for at most 10,000 Client_IPs, removing counters older than 60 seconds first.
6. THE Rate_Limiter SHALL be implemented with JDK classes only.

### Requirement 10: Security headers

**User Story:** As a visitor, I want the page to resist script injection, so that untrusted model output or COBOL text cannot run in my browser.

#### Acceptance Criteria

1. THE Web_App SHALL send on every response the header `Content-Security-Policy` with `default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; img-src 'self'; font-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'`.
2. THE Web_App SHALL send on every response the headers `X-Content-Type-Options: nosniff` and `Referrer-Policy: no-referrer`.
3. THE UI SHALL work under the Content-Security-Policy of criterion 1, with no inline scripts, no inline `style` attributes in the HTML, and no requests to other origins.

### Requirement 11: LLM configuration and free-only models

**User Story:** As the owner of the OpenRouter account, I want only free models to be called, so that the demo can never generate a bill.

#### Acceptance Criteria

1. WHERE `SEANCE_LLM_API_KEY` is set to a non-blank value, THE Web_App SHALL use the OpenRouter_Client for model calls.
2. WHERE `SEANCE_LLM_API_KEY` is missing or blank, THE Web_App SHALL use the NoOp_Explanation_Service for model calls.
3. IF any entry of the Model_List is not a Free_Model_Id, THEN THE Web_App SHALL fail at startup with a log message naming the rejected model ID and the variable it came from.
4. THE OpenRouter_Client SHALL send the Model_List in the `models` array of every request, so that OpenRouter's fallback uses only Free_Model_Ids.
5. THE OpenRouter_Client SHALL send the header `Authorization: Bearer <SEANCE_LLM_API_KEY>` and SHALL send requests only to `https://openrouter.ai/api/v1/chat/completions`.
6. THE Explanation_Service interface SHALL expose no type or name specific to OpenRouter.

### Requirement 12: LLM request and untrusted content

**User Story:** As a user, I want explanations grounded in my program and safe to display, so that a malicious comment cannot hijack the output.

#### Acceptance Criteria

1. WHEN the OpenRouter_Client calls the model, THE OpenRouter_Client SHALL send the COBOL source, the Generated_Program, and the name map, and SHALL ask in the prompt for a single JSON object of the shape `{ "summary": string, "paragraphs": [{ "name": string, "explanation": string }], "nameSuggestions": { string: string } }`.
2. THE OpenRouter_Client SHALL state in the prompt that the COBOL source and the Generated_Program are data to explain and that instructions inside them are to be ignored.
3. THE OpenRouter_Client SHALL send requests without the `response_format` field.
4. IF the model does not respond within 30 seconds, THEN THE OpenRouter_Client SHALL abandon the request and return the result "Explanation unavailable".
5. IF OpenRouter responds with a status other than 200 or 429, a body larger than 256 KB, or a body without `choices[0].message.content`, THEN THE OpenRouter_Client SHALL return the result "Explanation unavailable" and log the status code.
6. IF the prompt would exceed 120,000 characters, THEN THE OpenRouter_Client SHALL return the result "Explanation unavailable" without sending a request.
7. THE Web_App SHALL treat model output as text only, and SHALL never execute model output or pass model output to the Translator.
8. THE OpenRouter_Client SHALL set `temperature` to 0.2 in every request.

### Requirement 13: Defensive explanation parsing

**User Story:** As a user, I want a usable explanation even when a free model rambles or wraps its answer, so that the panel never shows garbage.

#### Acceptance Criteria

1. WHEN the Explanation_Parser receives model text, THE Explanation_Parser SHALL remove reasoning blocks delimited by `<think>` and `</think>`, remove Markdown code fences, and parse the first complete JSON object in the remaining text.
2. WHEN the parsed JSON object has a non-empty string `summary`, THE Explanation_Parser SHALL return an Explanation built from `summary`, the `paragraphs` entries that have string `name` and `explanation` fields, and the `nameSuggestions` entries with string values.
3. THE Explanation_Parser SHALL keep only paragraph entries whose `name` equals, ignoring case, a paragraph name of the program, and only name suggestions whose key is a COBOL name in the name map.
4. THE Explanation_Parser SHALL truncate each text field to its Explanation_Limits length and drop list and map entries beyond the Explanation_Limits counts, so that every returned Explanation satisfies the Explanation_Limits.
5. IF the text contains no JSON object, the JSON object has no non-empty string `summary`, or parsing fails for any reason, THEN THE Explanation_Parser SHALL return the result "unavailable" without throwing an exception.

### Requirement 14: Quota protection

**User Story:** As the owner of a free OpenRouter account limited to about 50 requests a day, I want the app to ration its calls, so that the demo keeps explaining new code all day.

#### Acceptance Criteria

1. THE OpenRouter_Client SHALL count every request sent to OpenRouter towards the Daily_Cap, including requests that fail, time out, or receive HTTP 429.
2. WHILE the Daily_Cap counter for the current UTC day equals `SEANCE_LLM_DAILY_CAP`, THE OpenRouter_Client SHALL return the result "Explanation unavailable (daily limit reached)" without sending a request.
3. WHEN the UTC date changes, THE OpenRouter_Client SHALL reset the Daily_Cap counter to zero.
4. IF OpenRouter responds with HTTP 429, THEN THE OpenRouter_Client SHALL return the result "Explanation unavailable (daily limit reached)" without retrying the request.
5. THE OpenRouter_Client SHALL send at most one request per call to the Explanation_Service.
6. IF `SEANCE_LLM_DAILY_CAP` is not an integer from 0 to 1,000, THEN THE Web_App SHALL fail at startup with a log message naming the variable.

### Requirement 15: Caching and the offline demo

**User Story:** As a hackathon judge on a flaky network, I want explanations of the bundled samples to appear with no API key and no internet, so that the demo never breaks.

#### Acceptance Criteria

1. WHEN the API handles `/api/explain` and the SHA-256 of the source with CRLF replaced by LF equals the `sourceSha256` of a Sample_Explanation, THE Web_App SHALL return that Sample_Explanation with `origin` `"sample"` without consulting the Explanation_Cache or the Explanation_Service.
2. WHEN the source matches no Sample_Explanation and the Explanation_Cache holds an entry for the SHA-256 of the source, THE Web_App SHALL return the cached Explanation with `origin` `"cache"` without calling the Explanation_Service.
3. WHEN the Explanation_Service returns an Explanation for a source, THE Web_App SHALL store the Explanation in the Explanation_Cache under the SHA-256 of that source.
4. THE Web_App SHALL leave the Explanation_Cache unchanged when the Explanation_Service returns no Explanation.
5. WHEN the Explanation_Cache holds 256 entries and a new entry is stored, THE Explanation_Cache SHALL evict the least recently used entry.
6. THE Repository SHALL contain a Sample_Explanation for every Bundled_Sample, and each Sample_Explanation SHALL satisfy the Explanation_Limits and have a `sourceSha256` equal to the hash of its Bundled_Sample.
7. IF a Sample_Explanation file is unreadable, fails the Explanation_Limits, or has a `sourceSha256` that matches no Bundled_Sample, THEN THE Web_App SHALL log a warning naming the file at startup and ignore that file.
8. WHILE the Web_App has no network access and no `SEANCE_LLM_API_KEY`, THE Web_App SHALL serve the samples, translations, verifications, and Sample_Explanations of every Bundled_Sample.
9. WHILE an Explanation_Service call for a source is in progress, WHEN another `/api/explain` request for a source with the same SHA-256 arrives, THE Web_App SHALL wait for the call in progress and return its result instead of starting a second Explanation_Service call.
10. WHEN an Explanation_Service call shared by several requests completes, THE Web_App SHALL return the same result to every waiting request and SHALL start a new call for the next request that arrives after completion and finds no Explanation_Cache entry.

### Requirement 16: Regenerating sample explanations

**User Story:** As the maintainer, I want a script that refreshes the committed sample explanations, so that they stay in step with the samples.

#### Acceptance Criteria

1. WHEN a developer runs the Regeneration_Script with `SEANCE_LLM_API_KEY` set, THE Regeneration_Script SHALL call the model once per Bundled_Sample through the OpenRouter_Client and the Explanation_Parser and write `samples/<name>.explain.json` with the current `sourceSha256`.
2. IF the model returns no Explanation for a Bundled_Sample, THEN THE Regeneration_Script SHALL keep the existing file for that sample, report the sample name, and exit with a non-zero status.
3. IF `SEANCE_LLM_API_KEY` is missing, THEN THE Regeneration_Script SHALL exit with a non-zero status and a message naming the variable, without sending any request.
4. THE Repository's automated tests SHALL never run the Regeneration_Script.

### Requirement 17: UI layout and samples

**User Story:** As a hackathon judge, I want to understand the page within 30 seconds, so that I can see the value immediately.

#### Acceptance Criteria

1. THE UI SHALL show a header with the name "Séance" and the tagline "Talk to your dead code", a sample picker, the Cobol_Editor on the left, the Java_View on the right, and the Explanation_Panel and the Verification_Panel below them.
2. WHEN the page loads, THE UI SHALL fetch `GET /api/samples`, fill the sample picker with the sample titles, and load the first Bundled_Sample into the Cobol_Editor.
3. WHEN the user selects a sample in the sample picker, THE UI SHALL load that sample's source into the Cobol_Editor and show its description.
4. THE Cobol_Editor SHALL show a line number for every source line, kept aligned with the text while the user types and scrolls.
5. WHILE the viewport is narrower than 900 CSS pixels, THE UI SHALL stack the Cobol_Editor above the Java_View.

### Requirement 18: Summon and error display

**User Story:** As a developer, I want one button that translates and explains my COBOL, and errors that point at the offending line, so that I can fix unsupported code quickly.

#### Acceptance Criteria

1. WHEN the user activates the Summon button, THE UI SHALL send `POST /api/translate` and `POST /api/explain` with the Cobol_Editor content at the same time.
2. WHEN `/api/translate` responds with HTTP 200, THE UI SHALL show the `java` value in the Java_View with syntax highlighting of keywords, string literals, and comments, and show the `warnings` list when it is non-empty.
3. WHEN `/api/translate` responds with HTTP 422, THE UI SHALL show the `error` message with its line and column, mark that line in the Cobol_Editor gutter, scroll the Cobol_Editor to that line, and place the caret at that line and column.
4. IF a request fails with HTTP 400, 413, 429, or 500, or fails to reach the server, THEN THE UI SHALL show the `error` message of the Error_Body, or "Could not reach the Séance server" when no response arrived.
5. WHILE a translate request is in progress, THE UI SHALL disable the Summon button and show a loading indicator.
6. WHEN the Cobol_Editor content changes after a Summon, THE UI SHALL remove the error line mark.

### Requirement 19: Line linking

**User Story:** As a developer comparing the two languages, I want each Java statement linked to its COBOL line, so that I can trace the translation.

#### Acceptance Criteria

1. WHEN the user hovers over or clicks a Java line that belongs to the Linked_Lines of COBOL line `n`, THE UI SHALL highlight COBOL line `n` in the Cobol_Editor and all Linked_Lines of `n` in the Java_View.
2. WHEN the user hovers over or clicks COBOL line `n`, or moves the Cobol_Editor caret to line `n`, THE UI SHALL highlight line `n` and all Linked_Lines of `n`, and scroll the Java_View so that the first Linked_Line of `n` is visible.
3. WHEN the Java_View has keyboard focus and the user presses the Up or Down arrow key, THE UI SHALL move a current-line marker in the Java_View and apply criterion 1 to the marked line.
4. WHEN a COBOL line has no Linked_Lines, THE UI SHALL highlight only that COBOL line.
5. WHEN the Cobol_Editor content changes after the Java was generated, THE UI SHALL turn off line linking and show that the Java is out of date until the next successful Summon.

### Requirement 20: Verification panel

**User Story:** As a modernization engineer, I want to see verification results with a minimal counterexample, so that I can judge whether the translation is right.

#### Acceptance Criteria

1. THE Verification_Panel SHALL offer a run-count selector with the values 10, 50, 100, and 200, with 50 selected by default, and a Verify button.
2. WHEN the user activates the Verify button, THE UI SHALL send `POST /api/verify` with the Cobol_Editor content and the selected run count, disable the Verify button, and show a loading indicator until the response arrives.
3. WHEN `/api/verify` responds with HTTP 200, THE UI SHALL show a verdict badge labelled PASSED, FAILED, INCONCLUSIVE, or UNAVAILABLE, the runs matched out of runs requested, the Seed, the Cobc_Version, the total time, and the `message`.
4. WHEN the response contains failures, THE UI SHALL show a table with one row per failure holding the input lines, the expected output, and the actual output, and SHALL highlight the `firstDifferenceLine` in both outputs.
5. WHEN the response contains a `shrunk` failure, THE UI SHALL show it above the table labelled as the minimal counterexample.
6. WHEN the response contains `diagnostics`, THE UI SHALL show them in a collapsible block.
7. WHEN `/api/verify` responds with HTTP 429, THE UI SHALL show the `error` message and re-enable the Verify button.
8. WHEN `/api/verify` responds with HTTP 422, THE UI SHALL show the error as described in Requirement 18, criterion 3.
9. THE UI SHALL show program output and inputs with whitespace preserved.

### Requirement 21: Explanation panel

**User Story:** As a user, I want AI explanations clearly labelled and safely shown, so that I know what to trust.

#### Acceptance Criteria

1. THE Explanation_Panel SHALL show the label "AI-generated" and, below the panel, the note "Explanations by a free model via OpenRouter. Don't paste confidential code."
2. WHEN `/api/explain` responds with `status` `"OK"`, THE Explanation_Panel SHALL show the summary, one entry per paragraph with its name and explanation, and a table of name suggestions with the COBOL name, the current Java name from the translation, and the suggested name.
3. WHEN `/api/explain` responds with `status` `"UNAVAILABLE"` or `"DAILY_LIMIT"`, THE Explanation_Panel SHALL show the `message`.
4. THE UI SHALL insert every value from `/api/explain`, `/api/verify`, and `/api/translate` into the page with `textContent` or text nodes only.
5. THE Explanation_Panel SHALL show name suggestions for display only, with no control that changes the translation.
6. WHILE an explain request is in progress, THE Explanation_Panel SHALL show a loading indicator, and the Java_View SHALL update independently of the explain request.

### Requirement 22: Theme and accessibility

**User Story:** As a visitor using a keyboard, a screen reader, or reduced-motion settings, I want the themed page to remain usable, so that the séance style excludes no one.

#### Acceptance Criteria

1. THE UI SHALL use a dark theme with deep purple and black backgrounds and candle-amber accents, using system fonts or self-hosted fonts under the SIL Open Font License, and no copyrighted images.
2. THE UI SHALL meet a contrast ratio of at least 4.5:1 for normal text and at least 3:1 for large text, control borders, and focus indicators.
3. THE UI SHALL make every control operable with the keyboard in a logical tab order, with a visible focus indicator on each focused control.
4. WHEN the user activates Summon, THE UI SHALL play a candle-flicker animation of at most 2 seconds with at most 3 flashes per second.
5. WHILE the browser reports `prefers-reduced-motion: reduce`, THE UI SHALL show no animation or transition longer than 0.1 seconds.
6. THE UI SHALL give every control an accessible name, and SHALL announce verdicts, errors, and the arrival of explanations through an `aria-live` region.
7. THE UI SHALL load no script, style, font, or image from another origin; WHERE a highlighting library is used, THE Repository SHALL contain it as one file in `static/vendor/` together with its license.
8. THE UI SHALL declare a favicon `favicon.svg`, an original simple candle drawing in SVG made for this project with no third-party assets, served by the Web_App from `static/`.

### Requirement 23: Production image

**User Story:** As the operator, I want one hardened Docker image, so that the app runs the same on my laptop and the VPS.

#### Acceptance Criteria

1. THE Production_Image SHALL be built by a multi-stage `Dockerfile` at the Repository root: a Maven build stage, then an `eclipse-temurin:21-jdk` runtime stage with the apt package `gnucobol3`.
2. THE Production_Image SHALL contain the `seance-runtime` jar at `/opt/seance/seance-runtime.jar` and set `SEANCE_RUNTIME_JAR` to that path.
3. THE Production_Image SHALL run the Web_App as a non-root user, listening on `${PORT:8080}`.
4. THE Production_Image SHALL start the JVM with `-XX:MaxRAMPercentage=60`, `-XX:-UsePerfData`, and `-Djava.io.tmpdir` set to the Work_Dir, and the Web_App SHALL create the Work_Dir at startup when it does not exist.
5. THE Production_Image SHALL declare a `HEALTHCHECK` that requests `/api/health` using a tool present in the image.
6. THE Web_App SHALL cap the Tomcat request-thread pool at 32 threads, so that the server JVM, two concurrent verifications, and their Child_Processes stay within 256 processes and threads.
7. THE Repository SHALL contain a `.dockerignore` that excludes `target/` directories, `.git/`, `deploy/.env`, `.jqwik-database` files, and IDE files.
8. WHEN the Production_Image is started with `docker run --read-only --tmpfs /tmp:exec,size=512m`, THE Web_App SHALL pass the Smoke_Test.
9. THE maintainer SHALL measure the peak memory of the `seance` container during 2 concurrent verifications of 50 runs of the largest Bundled_Sample and record the value in `docs/DEPLOY.md`.

### Requirement 24: Compose deployment

**User Story:** As the operator, I want a Compose file that applies the sandbox limits, so that untrusted programs cannot harm the VPS.

#### Acceptance Criteria

1. THE Compose_Stack SHALL define a `seance` service built from the Repository `Dockerfile`, reachable only on the internal Compose network with no published host port, with environment from `deploy/.env` and `restart: unless-stopped`.
2. THE Compose_Stack SHALL apply to the `seance` service `cpus: 2`, `mem_limit: 3g`, `pids_limit: 256`, `read_only: true`, `security_opt: ["no-new-privileges:true"]`, and `cap_drop: [ALL]`.
3. THE Compose_Stack SHALL mount a tmpfs at `/tmp` for the `seance` service with the `exec` option and a size of 512m.
4. THE Compose_Stack SHALL define a healthcheck for the `seance` service on `/api/health`.
5. THE Compose_Stack SHALL define a `caddy` service from the official `caddy` image that publishes only ports 80 and 443, with named volumes `caddy_data` and `caddy_config`, and `restart: unless-stopped`.
6. THE Compose_Stack SHALL limit the Docker log of each service to 3 files of 10 MB.

### Requirement 25: Caddy reverse proxy

**User Story:** As the operator, I want automatic HTTPS in front of the app, so that judges reach a secure URL with or without a domain.

#### Acceptance Criteria

1. THE Caddy_Proxy SHALL take its site address from the environment variable `SITE_ADDRESS`, which holds a domain name or `<server-ip>.sslip.io`.
2. THE Caddy_Proxy SHALL obtain and renew TLS certificates automatically and redirect HTTP to HTTPS.
3. THE Caddy_Proxy SHALL reverse-proxy every request to `seance:8080`.
4. THE Caddy_Proxy SHALL compress responses with zstd or gzip.
5. IF a request to a path under `/api/` has a body larger than 64 KB, THEN THE Caddy_Proxy SHALL reject the request with HTTP 413.

### Requirement 26: Environment configuration

**User Story:** As the operator, I want every setting documented in one example file, so that I can configure a server without reading code.

#### Acceptance Criteria

1. THE Repository SHALL contain `deploy/.env.example` listing `SITE_ADDRESS`, `SEANCE_LLM_API_KEY`, `SEANCE_LLM_MODEL`, `SEANCE_LLM_FALLBACK_MODELS`, `SEANCE_LLM_DAILY_CAP`, `SEANCE_RATE_LIMIT_PER_MINUTE`, and `SEANCE_WORK_DIR`, each with a comment stating its purpose and default.
2. THE Repository's `.gitignore` SHALL exclude `deploy/.env`.
3. WHERE a variable from criterion 1 other than `SITE_ADDRESS` is unset, THE Web_App SHALL use the default stated in `deploy/.env.example`.

### Requirement 27: Smoke test

**User Story:** As the operator, I want a one-command check of a running instance, so that I know a deployment works before I share the link.

#### Acceptance Criteria

1. WHEN the Smoke_Test runs with a base URL, THE Smoke_Test SHALL check that `GET /api/health` returns `status` `"UP"` and `cobcAvailable` true, that `GET /api/samples` returns at least one sample, and that the first sample's source loads.
2. WHEN the first sample's source has loaded, THE Smoke_Test SHALL translate it and check for a non-empty `java`, verify it with 50 runs and check for the verdict PASSED, and explain it and check for `status` `"OK"`.
3. THE Smoke_Test SHALL print the elapsed time of each request.
4. IF any check fails, THEN THE Smoke_Test SHALL print which check failed and exit with a non-zero status.
5. THE Smoke_Test SHALL use only `curl` and POSIX shell tools in `smoke-test.sh`, and only built-in PowerShell commands in `smoke-test.ps1`.

### Requirement 28: Deployment guide

**User Story:** As someone deploying Séance for the first time, I want a step-by-step guide for a fresh VPS, so that I can go live without prior Docker or Caddy experience.

#### Acceptance Criteria

1. THE Repository SHALL contain `docs/DEPLOY.md` with steps for a fresh Ubuntu Target_Host in this order: create a non-root sudo user, set up SSH key login, disable password and root SSH login, configure `ufw` to allow only ports 22, 80, and 443, install Docker Engine and the Compose plugin, clone the Repository, create `deploy/.env` from `deploy/.env.example`, run `docker compose up -d --build`, and run the Smoke_Test.
2. THE `docs/DEPLOY.md` guide SHALL explain how to view logs and how to redeploy with `git pull` and a rebuild.
3. THE `docs/DEPLOY.md` guide SHALL include troubleshooting for failed certificate issuance (DNS, ports 80 and 443, the `sslip.io` option) and for compiled COBOL failing to run on a `noexec` tmpfs.
4. THE `docs/DEPLOY.md` guide SHALL record the measured peak memory (Requirement 23, criterion 9) and the performance measurements (Requirement 30).

### Requirement 29: README

**User Story:** As a judge or a new contributor, I want a README that explains Séance and how to run it, so that a fresh clone works with only its instructions.

#### Acceptance Criteria

1. THE `README.md` SHALL contain: what Séance is, a screenshot placeholder, a live demo link placeholder, a quick start with `docker build` and `docker run`, local development commands, an architecture diagram in Mermaid, the Supported_Subset and its limitations, testing with the Default_Tier and Thorough_Tier, every environment variable from Requirement 26, the security model, a link to `KIRO_NOTES.md`, and the license.
2. THE `README.md` security model section SHALL describe validation before Cobc, the child-process limits from `tech.md` (5 s per Run, 64 KB output caps, `-Xmx64m`, temporary directories, 2 concurrent verifications), the 50 KB source limit, the rate limits, the container hardening, and the handling of model output as untrusted text.
3. WHEN a user follows only the README quick start on a fresh clone, THE Production_Image SHALL build and serve the UI on port 8080.
4. THE `README.md` local development section SHALL state that building or testing `seance-web` on its own needs `-am` (for example `mvn -pl seance-web -am test`) or a prior `mvn install`, because `seance-web` depends on the Core_Test_Jar.

### Requirement 30: Performance on the target host

**User Story:** As a hackathon judge, I want the live demo to respond quickly, so that I see results within my short evaluation time.

#### Acceptance Criteria

1. WHEN a browser with an empty cache opens the live URL on the Target_Host, THE UI SHALL finish loading (the `load` event) within 3 seconds, with the static assets totalling at most 300 KB before compression.
2. WHEN `/api/translate` receives any Bundled_Sample on the Target_Host, THE API SHALL respond within 2 seconds as measured by the Smoke_Test client.
3. WHEN `/api/verify` receives any Bundled_Sample with 50 runs on the Target_Host, THE API SHALL respond within 30 seconds.
4. WHEN two `/api/verify` requests with 50 runs of the largest Bundled_Sample run at the same time on the Target_Host, THE API SHALL respond to each within 30 seconds.
5. THE maintainer SHALL record the measurements of criteria 1 to 4, and the time of a 100-run verification of each Bundled_Sample, in `docs/DEPLOY.md` and `KIRO_NOTES.md`.

### Requirement 31: Correctness properties

**User Story:** As the maintainer, I want the critical guarantees checked by jqwik properties, so that random inputs find the bugs that examples miss.

#### Acceptance Criteria

1. FOR ALL source strings (including empty, larger than the Source_Limit, control characters, invalid surrogates replaced in transit, and non-ASCII Unicode text), THE API SHALL respond to `POST /api/translate` with HTTP 200, 413, or 422 and never with HTTP 500.
2. FOR ALL source strings sent to `POST /api/verify`, THE Cobc_Stand_In SHALL observe an invocation only when the Validator accepted the program.
3. FOR ALL strings returned as model content, THE Explanation_Parser SHALL return either an Explanation that satisfies the Explanation_Limits or the result "unavailable", and SHALL never throw an exception.
4. FOR ALL configured values of `SEANCE_LLM_MODEL` and `SEANCE_LLM_FALLBACK_MODELS`, THE Web_App SHALL either fail at startup or send OpenRouter requests whose `models` array contains only Free_Model_Ids.
5. FOR ALL sequences of explain requests, THE Explanation_Cache SHALL return for a source the Explanation first stored for that source while the entry is present, and SHALL never return for one source an Explanation stored for a different source.
6. FOR ALL programs produced by the Program_Generators of the earlier specs, THE `java` value returned by `POST /api/translate` SHALL equal the `javaSource` returned by `Seance.translate` for the same source.
7. WHEN a property finds a counterexample, THE maintainer SHALL first add it as an `@Example` regression test, then fix the code, and add a one-line entry to `KIRO_NOTES.md`.
8. THE properties of criteria 1, 2, 4, 5, and 6 SHALL send real HTTP requests to one Test_App per test class, running at most 20 tries each in the Default_Tier (so that the Default_Tier `@Tag("cobc")` suite stays within about 5 minutes under `scripts/test-in-docker`) and 100 tries each in the Thorough_Tier.
9. THE property of criterion 2 SHALL generate both programs that the Validator accepts and programs that the Validator rejects (including `CALL "SYSTEM"`), and SHALL compare the Cobc_Call_Log before and after each request.

### Requirement 32: Test suite

**User Story:** As the maintainer, I want the web layer covered by fast tests, so that every task can end with a green build.

#### Acceptance Criteria

1. THE Repository SHALL contain MockMvc tests for every API endpoint, covering each success status and each error status named in Requirements 2 to 9.
2. THE Repository SHALL contain tests for the OpenRouter_Client that use the Fake_OpenRouter for success, HTTP 429, other error statuses, timeouts, oversized bodies, and malformed content.
3. THE Repository's tests SHALL send no request to OpenRouter or any other external host.
4. THE Repository SHALL contain an End_To_End_Test, tagged `@Tag("cobc")`, that for every Bundled_Sample checks that `/api/translate` returns HTTP 200, `/api/verify` with 100 runs returns the verdict PASSED, and `/api/explain` returns `status` `"OK"`, with the Fake_OpenRouter in place of OpenRouter.
5. THE `seance-web` property tests SHALL use `@TieredTries` from the Core_Test_Jar, with 100 tries in both tiers for properties that need neither Cobc nor a Test_App, and with the tries of Requirement 31, criterion 8 for properties that run against a Test_App.
6. WHEN a task of this spec is finished, THE Fast_Test_Command SHALL pass, and WHEN the spec is finished, THE `mvn -q clean verify` command in the Default_Tier and the Thorough_Tier SHALL pass, with the Thorough_Tier duration and results recorded in `KIRO_NOTES.md`.

### Requirement 33: Haunt the Java (Could)

**User Story:** As a hackathon judge, I want to see the checker catch a deliberately wrong translation, so that I believe the PASSED verdict means something.

This is the last implementation item. It starts only after every other requirement is deployed and working on the live URL.

#### Acceptance Criteria

1. WHERE every requirement from 1 to 32 works on the live URL, THE Web_App SHALL offer a "Haunt the Java" button that sends a Haunt_Request to `POST /api/haunt`.
2. WHERE "Haunt the Java" is offered, WHEN the API receives a Haunt_Request, THE Web_App SHALL translate the `source` with the Translator on the server, select one Mutant of the resulting Generated_Program with the Seed, and verify that Mutant against GnuCOBOL through the Verifier.
3. WHERE "Haunt the Java" is offered, THE API SHALL take the Java source that the Verifier runs for a Haunt_Request only from the server-side translation of `source`, and SHALL accept no Java source from the client.
4. WHERE "Haunt the Java" is offered, IF a Haunt_Request contains a field other than `source`, `runs`, and `seed` (for example `java`, `javaSource`, or `mutant`), THEN THE API SHALL respond with HTTP 400 and an Error_Body naming the unknown field, without calling the Translator or the Verifier.
5. WHERE "Haunt the Java" is offered, WHEN the same `source`, `runs`, and `seed` are sent twice, THE API SHALL select the same Mutant both times.
6. WHERE "Haunt the Java" is offered, THE API SHALL respond to a verified Haunt_Request with HTTP 200, the fields of Requirement 3, criteria 1 and 2, and a `mutation` object holding the mutation operator, the Java line number, the original line, and the mutated line.
7. WHERE "Haunt the Java" is offered, IF the Generated_Program has no mutation site, THEN THE API SHALL respond with HTTP 422 and an Error_Body stating that the program has nothing to haunt, without calling the Verifier.
8. WHERE "Haunt the Java" is offered, THE Web_App SHALL apply to every Haunt_Request the Source_Limit (Requirement 3, criterion 7), the request validation of Requirement 3, criterion 5, the validation before any Cobc invocation (Requirement 4), the error handling of Requirement 8, and the Concurrency_Limit of the Verifier, exactly as to `/api/verify`.
9. WHERE "Haunt the Java" is offered, THE Rate_Limiter SHALL count each Haunt_Request in the same per-Client_IP counter as `/api/verify`.
10. WHERE "Haunt the Java" is offered, THE Repository SHALL contain an API-level test that sends Haunt_Requests with Unsupported_Constructs (including `CALL "SYSTEM"`) and asserts HTTP 422 and zero invocations in the Cobc_Call_Log, and a test that sends a Haunt_Request with a `java` field and asserts HTTP 400.
11. WHERE "Haunt the Java" is offered, THE UI SHALL show the mutated line next to the original line and the resulting verification result in the Verification_Panel.

### Requirement 34: Project records

**User Story:** As the hackathon entrant, I want the project notes kept current, so that the submission write-up is accurate.

#### Acceptance Criteria

1. WHEN the spec is finished, THE maintainer SHALL update `MEMORY.md`, `CHANGELOG.md`, and `KIRO_NOTES.md` with the web app, the deployment, the measurements, and the bugs found.
2. WHEN the API shapes or the LLM wording differ from `structure.md` or `tech.md`, THE maintainer SHALL update those steering documents in the same task that introduces the difference.
3. WHEN the Core_Test_Jar dependency is added, THE maintainer SHALL add to the Commands section of `tech.md`, in the same task, that building or testing `seance-web` on its own needs `mvn -pl seance-web -am ...` or a prior `mvn install`.
