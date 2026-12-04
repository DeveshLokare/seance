# Implementation Plan: web-app

## Overview

The plan follows the approved design and the user's ordering, so that a deployable app exists as early as possible. Tasks 1 and 2 build the API (errors, translate, samples, health, verify) and lock in validation before cobc with the Cobc_Stand_In. Tasks 3 and 4 add the production image, the Compose and Caddy deployment, the smoke test, and `docs/DEPLOY.md`; checkpoint 5 confirms the app can go live. Tasks 6 to 8 add the UI (Summon, verify panel, line linking). Tasks 9 and 10 add the LLM explanations. Tasks 11 to 13 add the theme and accessibility, the security headers and rate limits, and the README. Task 14 is the end-to-end test, task 15 the measurements, thorough-tier run, and project records. Task 16, "Haunt the Java", is the last implementation item and starts only after everything else is deployed and working on the live URL. Implementation language: Java 21, as in the design; the UI is static HTML, CSS, and vanilla JS.

Rules for every task:

- **Completion.** A task is complete only when the Fast_Test_Command `mvn test -DexcludedGroups=cobc` passes in the Default_Tier (on this machine Maven is called by its full path, see `MEMORY.md`). A task that touches cobc, Docker, or a `@Tag("cobc")` test is complete only when `scripts/test-in-docker` also passes in the Default_Tier.
- **Tests are required.** No task or sub-task is optional. Every `@Tag("cobc")` test calls `CobcAvailability.assumeCobc()` first. The Cobc_Stand_In tests and Property 2 are untagged and skip themselves on Windows (Requirement 4.7).
- **Properties.** Every property uses `@TieredTries` from the Core_Test_Jar, never `@Property(tries = …)`, and carries the comment `// Feature: web-app, Property N: <text>`. HTTP Properties 1, 2, 4, 5, 6 use `@TieredTries(20)` against one Test_App per class; Property 3 uses `@TieredTries(100)` (Requirements 31.8, 32.5).
- **Counterexample rule.** When a jqwik property finds a counterexample, first add it as a plain `@Example` regression test in the same `*Properties` class, then fix the code, then add a one-line entry to `KIRO_NOTES.md` describing the bug (Requirement 31.7).
- **Core and runtime changes.** `seance-core` and `seance-runtime` change only to fix bugs this spec uncovers, each with a regression test that fails before the fix, the fix, a one-line `KIRO_NOTES.md` entry, and a `CHANGELOG.md` entry (Requirement 1.2). The planned exceptions are the new `dev.seance.core.explain` package (task 9), the Core_Test_Jar (task 1), and the approved Haunt seam (`JavaMutator` to main code, `Verifier.verifyMutant`, task 16). A bug that needs a Supported_Subset extension or a `product.md` non-goal is raised with the user, not fixed.
- **No external hosts in tests.** OpenRouter is faked with a `com.sun.net.httpserver.HttpServer` on `127.0.0.1:0` (Fake_OpenRouter); controllers are tested with MockMvc (Requirement 32.3).
- **Documentation.** A task that adds a class, package, script, folder, or API shape that `structure.md` or `tech.md` does not describe updates the steering file in the same task (Requirement 34.2) and logs the change in `KIRO_NOTES.md` under "Steering".

## Tasks

- [x] 1. API foundation: build wiring, errors, translate, samples, health
  - [x] 1.1 Wire the build and the application skeleton
    - Root `pom.xml`: `seance-core` test-jar (`<type>test-jar</type>`) in `dependencyManagement`; `spring-boot-maven-plugin` in `pluginManagement`
    - `seance-core/pom.xml`: `maven-jar-plugin` with the `test-jar` goal, so the Core_Test_Jar carries `Tier`, `TieredTries`, `TieredTriesHook`, `CobcAvailability`, `RepoPaths`, `SampleFiles`, `ProgramArbitraries`, `TextArbitraries`
    - `seance-web/pom.xml`: test scope `seance-runtime`, `seance-core` test-jar, `jqwik`, `assertj-core`; `spring-boot-maven-plugin` `repackage`; resources `src/main/resources` plus `../samples` with `targetPath` `samples` and includes `*.cbl`, `*.md`, `*.explain.json`
    - `SeanceApplication.main` creates the `java.io.tmpdir` directory when missing, then starts Spring; `application.yml` as in the design (port `${PORT:8080}`, Tomcat `threads.max: 32`, error settings that never include stack traces, messages, or exceptions, whitelabel off, `seance.runtime-jar`, `seance.rate-limit-per-minute`)
    - `SeanceSettings` record (runtime jar; `SEANCE_RATE_LIMIT_PER_MINUTE` bound as a string and parsed as an integer from 1 to 10,000, start-up failure naming the variable); `CoreConfig` beans `CobcRunner` = `Verifier.defaultCobc()` and `Verifier` = `new Verifier(runtimeJar or null, cobcRunner)`
    - Documentation: add to the Commands section of `tech.md` that building or testing `seance-web` on its own needs `mvn -pl seance-web -am …` (for example `mvn -pl seance-web -am test`) or a prior `mvn install`; add the Core_Test_Jar to the test helpers section of `structure.md`; create `README.md` with a "Local development" section holding the same note (the rest of the README is task 13)
    - _Requirements: 1.1, 1.4, 1.5, 1.6, 23.4, 23.6, 26.3, 29.4, 34.2, 34.3_

  - [x] 1.2 Write the build and settings tests
    - `BuildStructureTest` in `seance-core`: `seance-core` declares the `test-jar` goal; `seance-web` has `seance-runtime` and the `seance-core` test-jar at test scope only, and no dependency outside the `tech.md` list
    - `SeanceSettingsTest`: rate-limit values `0`, `10001`, `abc` fail with a message naming `SEANCE_RATE_LIMIT_PER_MINUTE`; unset gives 10
    - `SeanceApplicationTest`: the temp directory is created when missing; the context starts with a blank runtime jar; `server.tomcat.threads.max` is 32
    - Run `mvn -pl seance-web -am test` from a clean local repository state and record in `KIRO_NOTES.md` that it passes without `mvn install`
    - _Requirements: 1.4, 1.5, 1.6, 23.4, 23.6_

  - [x] 1.3 Implement the error layer and request parsing
    - `ErrorBody`, `ErrorResponses.write`, `BadRequestException`, `SourceTooLargeException`, `BodyTooLargeException`, `ApiExceptionHandler` (the full error table of the design, including `TranslationException` with a cause → fixed text with the line, cause logged; any other exception → 500 "Something went wrong on our side. Please try again." logged with stack trace), `ErrorBodyController` at `/error`
    - `BodySizeLimitFilter` for `/api/*` (Content-Length over 131,072 → 413 at once; otherwise a stream that throws `BodyTooLargeException` past 131,072 bytes, mapped to 413 through the cause chain); `WebConfig` registers it
    - `RequestReader` (`source`, `runs`, `seed` with the design's exact messages, all POST endpoints bind `JsonNode` and consume `application/json`), `SourceGuard` (UTF-8 bytes over `Verifier.MAX_SOURCE_BYTES` → 413 naming the limit and the size), `SourceLog.describe` (`sha256=<12 hex> bytes=<n>`)
    - _Requirements: 2.3, 2.4, 3.5, 8.1, 8.2, 8.3, 8.4, 8.5_

  - [x] 1.4 Implement translate, samples, and health
    - `TranslateController` and `TranslateResponse(java, className, warnings, names)` with `names` in `nameMap` order; `SourceGuard` runs before `Seance.translate`
    - `SampleCatalog` loading `classpath*:samples/*.cbl` and `<id>.md` (title from the first line without `# `, description from the next non-blank line); `SampleController` for `GET /api/samples` (sorted by id) and `GET /api/samples/{id}` (id checked against `[a-z0-9]+(-[a-z0-9]+)*` before lookup, else 404)
    - `HealthController` returning `{ status: "UP", cobcAvailable, cobcVersion }` from `cobcRunner.status()` only
    - Update the HTTP API section of `structure.md` (translate, samples, health shapes) and add the `api/`, `service/`, `config/`, `guard/` packages
    - _Requirements: 2.1, 2.2, 2.5, 6.1, 6.2, 6.3, 6.4, 7.1, 7.2, 7.3, 34.2_

  - [x] 1.5 Write the MockMvc and unit tests for tasks 1.3 and 1.4
    - `RequestReaderTest` (each 400 message; `runs` 0, 201, 1.5, `"10"`, 2^31; `seed` out of range, non-string, `+5`, 20 digits), `SourceGuardTest` (51,200 bytes accepted, 51,201 rejected, multi-byte characters counted as bytes), `BodySizeLimitFilterTest` (Content-Length over the limit, chunked body over the limit, exactly 131,072 accepted)
    - Translate: 200 shape and `names` order; 422 with message, line, column; 413 without calling the Translator; 400 for malformed JSON, missing or non-string `source`; 415 for a wrong Content-Type; 405 and 404 Error_Body shapes; 500 with the fixed text and a logged stack trace
    - A leak test scanning representative error bodies for `Exception`, `/`, `\\`, and `at dev.seance`; a log-capture test showing a submitted source is logged as hash and length, never as text
    - Samples: list sorted with titles and descriptions; source loads; unknown id and `../x` give 404 Error_Body. Health: cobc available and unavailable (mocked `CobcRunner`), and only `status()` is called
    - _Requirements: 2.1, 2.2, 2.3, 2.4, 6.1, 6.2, 6.3, 7.1, 7.2, 7.3, 8.1, 8.2, 8.3, 8.4, 8.5, 32.1_

  - [x] 1.6 Add the `TestApp` test helper
    - `dev.seance.web.TestApp` (test code): starts `SeanceApplication` with `SpringApplicationBuilder` and explicit `@TestConfiguration` sources, passing `--server.port=0`, `--seance.rate-limit-per-minute=10000`, `--seance.llm.api-key=`, and `--seance.runtime-jar=<CobolNumeric code source>` as command-line arguments; exposes the port and `post(path, json)` / `get(path)` helpers on a `java.net.http.HttpClient`; `AutoCloseable`
    - `TestAppTest`: starts, answers `GET /api/health`, and stops
    - _Requirements: 31.8_

  - [x] 1.7 Write property test for the translate endpoint's status codes
    - **Property 1: The API never returns 500 for user input, and 422 bodies locate the error**
    - `TranslateApiProperties`, one Test_App started in `@BeforeContainer`; `TextArbitraries.arbitraryText()` plus edge seeds (empty, 51,201-byte and 200 KB strings, control characters, unpaired surrogates, non-ASCII); status in {200, 413, 422}; for 422, `line` and `column` equal those of `Seance.translate` on the same text
    - **Validates: Requirements 31.1, 2.2, 8.1, 8.2**

  - [x] 1.8 Write property test for translate matching the core
    - **Property 6: The translate endpoint matches the core exactly**
    - In `TranslateApiProperties` (same Test_App): `ProgramArbitraries.arbitraryProgram()` printed with `CobolPrinter.print`; `java`, `names` (entries and order), and `warnings` equal the `TranslationResult` of `Seance.translate`
    - **Validates: Requirements 31.6, 2.1, 2.5**

- [x] 2. Verify endpoint and validation before cobc
  - [x] 2.1 Implement the verify endpoint
    - `VerifyService` (logs `SourceLog.describe`, builds `VerifyOptions` with runs and optional seed, calls `verifier.verify`, no logic of its own), `ReportMapper` (`passed`, `runs` = runs executed, `seed` as a decimal string, `Optional` → `null`, failures and `shrunk` with the fields of Requirement 3.2, fixed public UNAVAILABLE texts with the original logged at WARN), `Redactor` (temp-directory paths in `diagnostics` → `<work>`), `BusyException` → 429 with `Retry-After: 5`
    - `VerifyController` and the `VerifyResponse`, `Failure`, `Shrunk`, `Timings` records; update the verify shape in the HTTP API section of `structure.md`
    - _Requirements: 3.1, 3.2, 3.3, 3.4, 3.5, 3.6, 3.7, 3.8, 4.1, 8.3, 8.5, 34.2_

  - [x] 2.2 Write the verify MockMvc and mapper tests
    - With a mocked `Verifier`: each verdict PASSED, FAILED, INCONCLUSIVE, UNAVAILABLE maps to 200 with every field; `passed` only for PASSED; omitted `runs` passes `VerifyOptions.DEFAULT_RUNS`; a given `seed` reaches the Verifier (argument captor) and a `Long.MIN_VALUE` seed round-trips as a string; 400 for bad `runs` and `seed` naming the field and range; 413 without calling the Verifier; 422 from a `SeanceException`; BUSY gives 429 with `Retry-After: 5` and the busy text
    - `ReportMapperTest`: null `firstDifferenceLine`, `shrunk` budget fields, UNAVAILABLE message replaced for missing cobc and missing runtime, diagnostics redacted
    - _Requirements: 3.1, 3.2, 3.3, 3.4, 3.5, 3.6, 3.7, 3.8, 8.3, 32.1_

  - [x] 2.3 Build the Cobc_Stand_In and the guard tests
    - `dev.seance.web.guard.CobcStandIn` (test code, `AutoCloseable`): `assumeFalse` on Windows; temp `bin/cobc` POSIX script with LF endings that appends `"$*"` to the Cobc_Call_Log, answers `--version` with `cobc (GnuCOBOL) 3.2.0`, and fails every compile with exit 1; permissions `rwxr-xr-x`; asserts the log path holds no `'`; `runner()`, `calls()`, `close()`
    - `StandInCobcConfig` (`@Primary CobcRunner` and `@Primary Verifier` over the stand-in) and `CobcGuardTest` with one Test_App: a `@ParameterizedTest` over a bundled sample with `CALL "SYSTEM" USING WS-CMD`, `CALL 'PROG'`, `EVALUATE`, `GO TO`, `STRING`, and `OPEN INPUT` spliced in, each giving 422 naming the construct and line with `calls()` unchanged; a positive control where an accepted sample gives 200 and the log gains a line containing `-x -o prog prog.cbl`
    - The tests are untagged, so they run in the Default_Tier; run `scripts/test-in-docker` and confirm from the Surefire report that they ran and were not skipped on Linux
    - If the core is found to call cobc before validation, fix the ordering in `seance-core` under the core-change rule
    - _Requirements: 4.1, 4.2, 4.3, 4.4, 4.5, 4.6, 4.7_

  - [x] 2.4 Write property test for validation before cobc
    - **Property 2: GnuCOBOL only ever sees validated programs**
    - `CobcGuardProperties` with `StandInCobcConfig`: one third accepted printed programs, one third the same with an unsupported statement (including `CALL "SYSTEM"`) spliced in after `PROCEDURE DIVISION.`, one third arbitrary text; oracle `Seance.translate` in the test JVM; rejected → 422 and `calls()` unchanged; accepted and not BUSY → `calls()` grew; `Statistics.collect` shows both classes occur
    - **Validates: Requirements 31.2, 31.9, 4.1, 4.2**

- [x] 3. Production image
  - [x] 3.1 Write the `Dockerfile` and `.dockerignore`
    - Multi-stage `Dockerfile` as in the design: Maven build stage with `-DskipTests` (never `-Dmaven.test.skip=true`, which would drop the Core_Test_Jar); runtime stage `eclipse-temurin:21-jdk` with apt `gnucobol3` and `curl`, a `cobc --version` check for 3.x, non-root user `seance` (uid 10001); runtime jar at `/opt/seance/seance-runtime.jar`; `SEANCE_RUNTIME_JAR`, `SEANCE_WORK_DIR=/tmp/seance`, `HOME=/tmp`; `HEALTHCHECK` with curl on `/api/health`; entrypoint `exec java -XX:MaxRAMPercentage=60 -XX:-UsePerfData -Djava.io.tmpdir=$SEANCE_WORK_DIR -jar …`
    - Make the `seance-web` jar name used here agree with the regeneration scripts of task 10.5
    - `.dockerignore`: `**/target/`, `.git/`, `deploy/.env`, `**/.jqwik-database`, `.idea/`, `.vscode/`, `*.iml`, `.kiro/`
    - _Requirements: 23.1, 23.2, 23.3, 23.4, 23.5, 23.7_

  - [x] 3.2 Write the image file checks
    - `DeploymentFilesTest` in `seance-web` (reads repository files through `RepoPaths`): the runtime base is `eclipse-temurin:21-jdk`, `gnucobol3` is installed and `gnucobol4` is not, `-Dmaven.test.skip` is absent, `USER` is not root, `HEALTHCHECK` targets `/api/health`, the entrypoint has `-XX:MaxRAMPercentage=60`, `-XX:-UsePerfData`, and `-Djava.io.tmpdir`; `.dockerignore` holds every entry of 3.1
    - _Requirements: 23.1, 23.2, 23.3, 23.4, 23.5, 23.7_

  - [x] 3.3 Build and run the image locally
    - `docker build -t seance .`, then `docker run --read-only --tmpfs /tmp:exec,size=512m -p 8080:8080 seance`; with curl check that `/api/health` reports `cobcAvailable` true, the samples list loads, and one sample translates and verifies PASSED with 50 runs; check `docker inspect` health status becomes healthy
    - Record the image size and any surprise in `KIRO_NOTES.md`
    - _Requirements: 23.3, 23.4, 23.5, 23.8_

- [x] 4. Deployment files, smoke test, and deployment guide
  - [x] 4.1 Write `deploy/`
    - `deploy/docker-compose.yml` as in the design: `seance` built from `../Dockerfile`, `env_file: .env`, `expose` only, `cpus: 2`, `mem_limit: 3g`, `pids_limit: 256`, `read_only: true`, `no-new-privileges:true`, `cap_drop: [ALL]`, tmpfs `/tmp:exec,size=512m`, healthcheck, `restart: unless-stopped`; `caddy:2` publishing only 80 and 443, `SITE_ADDRESS` only, volumes `caddy_data` and `caddy_config`; json-file logging `10m` × 3 for both
    - `deploy/Caddyfile` (`{$SITE_ADDRESS}`, `encode zstd gzip`, `request_body /api/*` `max_size 64KB`, `reverse_proxy seance:8080`); `deploy/.env.example` with the seven variables, each with purpose and default; `.gitignore` excludes `deploy/.env`
    - _Requirements: 24.1, 24.2, 24.3, 24.4, 24.5, 24.6, 25.1, 25.2, 25.3, 25.4, 25.5, 26.1, 26.2_

  - [x] 4.2 Write the smoke-test scripts
    - `scripts/smoke-test.sh <base-url>` (curl and POSIX tools only) and `scripts/smoke-test.ps1` (built-in PowerShell only): health `UP` with `cobcAvailable` true, at least one sample, first sample source loads, translate gives non-empty `java`, verify with 50 runs gives PASSED; print each request's elapsed time; on failure print the check name and exit non-zero
    - The explain check (`status` `"OK"`) is added in task 10.6, when `/api/explain` exists
    - _Requirements: 27.1, 27.2, 27.3, 27.4, 27.5_

  - [x] 4.3 Write `docs/DEPLOY.md`
    - Fresh Ubuntu Target_Host steps in the order of Requirement 28.1 (sudo user, SSH keys, no password or root login, `ufw` 22/80/443, Docker Engine and Compose plugin, clone, `deploy/.env` from the example, `docker compose up -d --build`, smoke test); logs and redeploy with `git pull` and rebuild; troubleshooting for certificates (DNS, ports 80 and 443, `<ip>.sslip.io`) and for a `noexec` tmpfs ("Permission denied" on every COBOL run)
    - Add a "Measurements" section to be filled in task 15
    - _Requirements: 28.1, 28.2, 28.3_

  - [x] 4.4 Extend the deployment file checks
    - In `DeploymentFilesTest`: Compose limits and options of 4.1 on `seance`, no `ports` on `seance`, caddy ports only 80 and 443, logging on both services; Caddyfile site address, 64KB `request_body` on `/api/*`, encode, reverse proxy target; `.env.example` lists all seven variables and its defaults equal the `application.yml` defaults; `.gitignore` excludes `deploy/.env`; `smoke-test.sh` calls no tool outside curl and POSIX shell tools (no `jq`)
    - Run `docker compose -f deploy/docker-compose.yml config` with a copy of `.env.example` to confirm the file is valid
    - _Requirements: 24.1, 24.2, 24.3, 24.4, 24.5, 24.6, 25.1, 25.3, 25.4, 25.5, 26.1, 26.2, 26.3, 27.5_

  - [x] 4.5 Run the smoke test against the read-only container
    - Start the image as in 3.3 and run both smoke-test scripts against `http://localhost:8080`; record the timings in `KIRO_NOTES.md`
    - _Requirements: 23.8, 27.1, 27.3_

- [x] 5. Checkpoint: deployable app
  - Ensure all tests pass (Fast_Test_Command and `scripts/test-in-docker` in the Default_Tier) and the smoke test passes against the local read-only container, ask the user if questions arise. Tell the user the app can now go live by following `docs/DEPLOY.md`.

- [x] 6. Minimal UI: Summon, Java view, errors
  - [x] 6.1 Write `index.html`, `styles.css`, and `app.js`
    - `index.html`: header with "Séance" and "Talk to your dead code", sample picker and description, Cobol_Editor (`textarea wrap="off" spellcheck="false"` over a gutter backdrop), Summon button, Java_View, warnings and error areas, a visually hidden `aria-live="polite"` region, empty sections for the explanation and verification panels; `<script type="module" src="app.js">`; no inline scripts, no `style` attributes, no event-handler attributes
    - `styles.css`: two-column layout that stacks below 900 CSS pixels, basic dark colours (full theme in task 11)
    - `app.js`: one `state` object; `fetchJson` (`{ ok, status, data, retryAfter }`, fixed text per status for non-JSON responses, "Could not reach the Séance server" on network failure); load samples and preload the first; gutter numbers kept in step on `input` and `scroll`; Summon sends `/api/translate` with a sequence number and ignores stale responses; small Java tokenizer highlighting keywords, string and char literals, and comments, one `<div class="jl">` per line; warnings list; on 422 show message with line and column, mark the gutter line, scroll, and place the caret with `setSelectionRange`; positions via CSSOM `element.style.transform`; disable Summon and show a loading indicator while translating; remove the error mark on edit; every server value inserted with `textContent` or text nodes
    - _Requirements: 10.3, 17.1, 17.2, 17.3, 17.4, 17.5, 18.1, 18.2, 18.3, 18.4, 18.5, 18.6, 21.4_

  - [x] 6.2 Write the static asset tests
    - `StaticAssetsTest` (MockMvc): `/`, `/app.js`, `/styles.css` are served with the right content types; `index.html` has no `<script>` without `src`, no `style=`, no `on…=` attributes; `app.js` contains no `innerHTML`, `outerHTML`, `insertAdjacentHTML`, `document.write`, `eval(`, or `new Function`; no static file references another origin (`http://` or `https://` URLs, `//` protocol-relative links)
    - _Requirements: 10.3, 21.4, 22.7_

- [x] 7. Verification panel
  - [x] 7.1 Add the verification panel to the UI
    - Run-count `<select>` with 10, 50, 100, 200 (50 selected) and a Verify button; send `/api/verify` with the editor text and the count, disable the button, show a loading indicator
    - On 200: verdict badge, runs matched out of runs requested, Seed, Cobc_Version, total time, `message`; the `shrunk` failure above the failures table labelled "Minimal counterexample"; failures table with input lines, expected, and actual in `<pre>`, with `firstDifferenceLine` highlighted in both outputs; `diagnostics` in a `<details>` block
    - On 429 show the `error` and re-enable Verify; on 422 reuse the editor error mark of 6.1; announce the verdict and errors in the `aria-live` region
    - _Requirements: 20.1, 20.2, 20.3, 20.4, 20.5, 20.6, 20.7, 20.8, 20.9, 21.4, 22.6_

  - [x] 7.2 Extend the static asset tests for the panel
    - In `StaticAssetsTest`: the run-count options are exactly 10, 50, 100, 200 with 50 selected; the panel has a Verify button with an accessible name; `app.js` still passes the unsafe-API scan of 6.2
    - _Requirements: 20.1, 21.4_

- [x] 8. Line linking
  - [x] 8.1 Implement line linking in `app.js`
    - `linkJava(javaText)` returning `cobolOf` and `javaOf` with the design's rule (a `// L<n>:` marker starts a link; a blank line or `    }` ends it; the closing line is not linked)
    - Hover or click on a Java line highlights its COBOL line and all its Linked_Lines; hover, click, or caret on COBOL line `n` highlights `n` and its Linked_Lines and scrolls the first one into view; a COBOL line without links highlights only itself
    - Java_View focusable (`tabindex="0"`) with Up and Down moving a current-line marker that links like a hover
    - After an edit, linking turns off and the Java_View shows that it is out of date until the next successful Summon
    - _Requirements: 19.1, 19.2, 19.3, 19.4, 19.5_

  - [x] 8.2 Write the Line_Marker layout test
    - `LineMarkerLayoutTest` in `seance-web`: a Java port of the `linkJava` rule applied to the translation of every Bundled_Sample and of a fixed list of spliced programs; every marker line number lies within the COBOL source, every statement marker has at least one linked line, no link crosses a method's closing `    }`, and the closing line is unlinked. If the emitter layout breaks the rule, fix `linkJava` (not the translator)
    - _Requirements: 19.1, 19.2, 19.4_

- [x] 9. LLM core: explain package, parser, models, daily cap, OpenRouter client
  - [x] 9.1 Add `dev.seance.core.explain`
    - `ExplanationService`, `ExplanationRequest` (with `of(cobolSource, translation)` taking paragraph names from `FrontEnd.parse`), `Explanation` with `Paragraph`, sealed `ExplanationResult` (`Explained`, `Unavailable`, `DailyLimitReached`, constants `UNAVAILABLE_TEXT` = "Explanation unavailable" and `DAILY_LIMIT_TEXT` = "Explanation unavailable (daily limit reached)"), `NoOpExplanationService`; no Spring, no provider names
    - Unit tests: `ExplanationRequest.of` paragraph names and name-map order; NoOp returns `Unavailable`; an architecture check that the package imports no Spring and no `dev.seance.web` type
    - Change "Explanations unavailable" to "Explanation unavailable" in `tech.md` and add that Sample_Explanations are checked first and NoOp is used only for the model call; add the new types to `structure.md`
    - _Requirements: 1.3, 11.6, 34.2_

  - [x] 9.2 Implement `ExplanationLimits` and `ExplanationParser`
    - `ExplanationLimits` constants, surrogate-safe `truncate`, and `satisfies`
    - `ExplanationParser.parse(content, request)` following the design's seven steps (remove `<think>` blocks and an unmatched `</think>` prefix, drop fence lines, first complete JSON object from at most 20 `{` starting points, non-blank `summary`, paragraphs filtered to program paragraph names ignoring case and stored in the program's spelling, suggestions filtered to name-map keys, truncation); never throws
    - `ExplanationParserTest`: wrapped in `<think>`, unclosed `</think>`, fenced JSON, text before and after the object, braces inside strings, duplicate paragraph names, unknown names dropped, too many entries dropped, long fields truncated, missing or blank summary → unavailable, no JSON → unavailable
    - _Requirements: 13.1, 13.2, 13.3, 13.4, 13.5_

  - [x] 9.3 Write property test for explanation parsing
    - **Property 3: Explanation parsing is total and bounded**
    - `ExplanationParserProperties`, `@TieredTries(100)`, no Spring context: `TextArbitraries` plus edge seeds (empty, `<think>` with and without a closing tag, fences, nested and truncated JSON, duplicate keys, more than 20 `{`, very long fields, lone surrogates); the result is `Unavailable` or an `Explained` whose Explanation satisfies `ExplanationLimits` and names only program paragraphs and name-map keys; never throws
    - **Validates: Requirements 31.3, 13.2, 13.3, 13.4, 13.5**

  - [x] 9.4 Implement `ModelList`, `DailyCap`, and the LLM configuration
    - `ModelList.parse(model, fallbacks)` with the design's defaults, splitting, de-duplication, the `:free` pattern, and an `IllegalStateException` naming the variable and the escaped ID
    - `DailyCap(cap, clock)` with UTC-day reset and the slot taken before sending
    - `SeanceSettings` LLM block (`api-key`, `model`, `fallback-models`, `daily-cap` parsed as an integer from 0 to 1,000 with a failure naming `SEANCE_LLM_DAILY_CAP`); `LlmSettings.toString()` masks the key; `LlmConfig` validates the Model_List at start-up whether or not a key is set, and wires `OpenRouterClient` for a non-blank key, else `NoOpExplanationService`; `HttpClient` with 10 s connect timeout and no redirects
    - Tests: `ModelListTest` (defaults, blank fallbacks, duplicates, whitespace and control characters, paid IDs rejected naming the variable); `DailyCapTest` (count up to the cap, cap 0, rollover at 00:00 UTC with a fixed clock); start-up examples with `SpringApplicationBuilder` that fail for a paid model and for a bad daily cap with the variable named, and wire NoOp when the key is blank
    - _Requirements: 8.5, 11.1, 11.2, 11.3, 14.1, 14.3, 14.6, 26.3_

  - [x] 9.5 Implement `PromptBuilder` and `OpenRouterClient`
    - `PromptBuilder` with the design's system and user prompts (data, not instructions; paragraph list; name map; COBOL and Java between markers) and the total length
    - `OpenRouterClient` following the design's pseudocode: 120,000-character check before anything else, 4-permit in-flight semaphore, `DailyCap` slot, body `{ models, messages, temperature: 0.2 }` with no `model` and no `response_format`, `Authorization: Bearer`, `CappedBodyHandler` at 262,144 bytes, 30 s response timeout (injectable for tests through a package-private constructor), 429 → `DailyLimitReached` without retry, other non-200 → `Unavailable` with the status logged, content from `choices[0].message.content` passed to the parser, every exception → `Unavailable`; the production endpoint is the fixed OpenRouter URL
    - `FakeOpenRouter` test helper and `OpenRouterClientTest`: good reply; reply wrapped in `<think>` and fences; 429 (counts against the cap, exactly one request); 402 and 500; slow handler hitting the shortened timeout; body over 256 KB; malformed and missing content; oversized prompt sends nothing and takes no slot; spent cap sends nothing; a fifth concurrent call returns `Unavailable` while four are in flight; captured request has `models` only, `temperature` 0.2, the Bearer header, and the injection warning; no log line contains the key
    - _Requirements: 5.7, 11.4, 11.5, 12.1, 12.2, 12.3, 12.4, 12.5, 12.6, 12.7, 12.8, 14.1, 14.2, 14.4, 14.5, 32.2, 32.3_

- [x] 10. Explain endpoint, caching, sample explanations, explanation panel
  - [x] 10.1 Implement the explain endpoint and caches
    - `ExplanationCache` (access-order `LinkedHashMap`, capacity 256, synchronized); `ExplainService` following the design (translate, Sample_Explanation by the CRLF-normalized hash, cache by the exact hash, single-flight with the in-flight entry removed before the shared future completes, cache only `Explained`); `ExplainController` and `ExplainResponse` with `status`, `message`, `origin`, `summary`, `paragraphs`, `nameSuggestions`
    - `SampleCatalog` loads `<id>.explain.json`, accepts a file only when it parses, satisfies `ExplanationLimits`, and has a matching `sourceSha256`, and otherwise logs a WARN naming the file and ignores it
    - Update the explain shape in the HTTP API section of `structure.md`
    - _Requirements: 5.1, 5.2, 5.3, 5.4, 5.5, 5.6, 6.4, 15.1, 15.2, 15.3, 15.4, 15.5, 15.7, 15.9, 15.10, 34.2_

  - [x] 10.2 Write the explain tests
    - `ExplanationCacheTest`: capacity 3, eviction of the least recently used entry after reads
    - `ExplainServiceTest`: a sample source with CRLF line endings matches its Sample_Explanation; cache hit gives `origin` `"cache"` with no service call; `Unavailable` is not cached; single-flight with a `CountDownLatch` (two threads, one call, same result); after an `Unavailable` shared result a new request starts a new call; after an `Explained` one it is served from the cache
    - MockMvc: OK, UNAVAILABLE, and DAILY_LIMIT response shapes and texts; 422 without calling the service; 413 without calling the Translator
    - `SampleCatalogTest`: a good file, a wrong hash, an oversized field, and an unreadable file (WARN naming the file, file ignored)
    - _Requirements: 5.1, 5.2, 5.3, 5.5, 5.6, 15.1, 15.2, 15.4, 15.5, 15.7, 15.9, 15.10, 32.1_

  - [x] 10.3 Write property test for free-only models
    - **Property 4: Only free models are ever requested**
    - `FreeModelProperties` with `FakeOpenRouterConfig` (a `@Primary ExplanationService` that builds a real `OpenRouterClient` against the Fake_OpenRouter from a holder): model and fallback strings from free IDs, paid IDs, blanks, IDs with whitespace or control characters, duplicates, and comma noise; `ModelList.parse` throws naming the variable, or one `/api/explain` request for a fresh template program (uniqueness from an `AtomicLong`) makes the Fake_OpenRouter record exactly one request whose `models` equals the list, all ending in `:free`, with no `model` field
    - **Validates: Requirements 31.4, 11.3, 11.4**

  - [x] 10.4 Write property test for cache correctness
    - **Property 5: The cache returns each source its own explanation**
    - `ExplanationCacheProperties` with `FakeExplanationConfig`: a pool of 1 to 8 template programs (not the bundled samples, uniqueness from an `AtomicLong`) and a sequence of 1 to 30 indices; the fake returns `"<sha256>#<call number>"` and `Unavailable` on the first call for odd pool indices; the responses are checked against a model of "first successful explanation per source", with `origin` `"model"` exactly when no earlier call succeeded and never another source's explanation
    - **Validates: Requirements 31.5, 15.2, 15.3, 15.4**

  - [x] 10.5 Add the Sample_Explanations and the regeneration script
    - `RegenerateExplanations` (`main` in `llm/`, no Spring context): missing key → exit 2 naming `SEANCE_LLM_API_KEY` with no request; one explain per `samples/*.cbl`; writes pretty-printed `<id>.explain.json` with `sourceSha256`; a sample without an Explanation keeps its old file, is printed, and makes the exit status 1
    - `scripts/regenerate-explanations.sh` and `.ps1` (build with `-pl seance-web -am package -DskipTests`, run through `PropertiesLauncher`, jar name agreeing with task 3.1)
    - Write `samples/<name>.explain.json` for all six Bundled_Samples: with the script if the user supplies a key, otherwise by hand from the sample source
    - Tests: `SampleExplanationFilesTest` (every Bundled_Sample has a file, the hash matches the CRLF-normalized source, `ExplanationLimits.satisfies` holds, paragraph names exist in the program); an offline example with no key showing samples, translate, the verify response shape, and every Sample_Explanation with `origin` `"sample"` all work; a source scan showing no test calls `RegenerateExplanations.main`
    - _Requirements: 15.6, 15.8, 16.1, 16.2, 16.3, 16.4_

  - [x] 10.6 Add the explanation panel and finish the smoke test
    - UI: Summon sends `/api/translate` and `/api/explain` at the same time with separate sequence numbers; the Java_View renders as soon as translate returns; the Explanation_Panel shows the "AI-generated" label, a loading indicator, the summary, one entry per paragraph, and a name-suggestion table (COBOL name, current Java name from `names`, suggested name) for display only; UNAVAILABLE and DAILY_LIMIT show the `message`; the note "Explanations by a free model via OpenRouter. Don't paste confidential code." below the panel; arrival announced in the `aria-live` region
    - Add the explain check (`status` `"OK"`) to both smoke-test scripts and re-run them against the local read-only container
    - `StaticAssetsTest`: the label and note texts are present; the unsafe-API scan still passes
    - _Requirements: 18.1, 21.1, 21.2, 21.3, 21.4, 21.5, 21.6, 22.6, 27.2_

- [x] 11. Theme and accessibility
  - [x] 11.1 Apply the theme and the accessibility pass
    - `styles.css`: the design's colour tokens (deep purple and black backgrounds, candle-amber accents), system font stacks, a 3 px focus outline on every control, the 1.6 s candle flicker with 4 opacity dips on Summon, `@media (prefers-reduced-motion: reduce)` setting `animation: none` and transitions to 0.01 s, and a comment recording the measured contrast ratios
    - `favicon.svg`: an original hand-drawn candle (body, wick, flame) in a 32×32 `viewBox` with presentation attributes only, declared in `index.html`
    - Every control has a `<label>` or `aria-label`; tab order follows the DOM (sample picker, editor, Summon, Java_View, run count, Verify, diagnostics)
    - _Requirements: 22.1, 22.2, 22.3, 22.4, 22.5, 22.6, 22.7, 22.8_

  - [x] 11.2 Write the theme and accessibility checks
    - `ThemeContrastTest`: parses the custom properties in `styles.css` and computes WCAG contrast ratios: text tokens at least 4.5:1 and focus and border tokens at least 3:1 on both `--bg` and `--panel`
    - `StaticAssetsTest`: `GET /favicon.svg` is 200 with `image/svg+xml` and the file holds no `<script`, `href=`, `style=`, or `<image`; `index.html` links it; the reduced-motion media query is present; no animation duration over 2 s; every `button`, `select`, and `textarea` has a label or `aria-label`; an `aria-live` region exists; the static assets total at most 300 KB
    - _Requirements: 22.2, 22.4, 22.5, 22.6, 22.8, 30.1_

- [x] 12. Security headers and per-IP rate limits
  - [x] 12.1 Implement the guard filters
    - `SecurityHeadersFilter` (the exact CSP of Requirement 10.1, `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`, set before the chain); `ClientIpResolver` (right-most valid `X-Forwarded-For` entry only for a loopback, RFC 1918, or `fc00::/7` peer; strict literal parsing, no DNS); `RateLimiter(limit, maxClients, clock)` sliding window with rejected requests not recorded, `Retry-After` of at least 1 s, and eviction of expired keys first, then the least recently used; `RateLimitFilter` with a verify bucket (also used for `/api/haunt` in task 16) and a separate explain bucket, counting every POST before the body is read
    - `WebConfig` order: security headers, rate limit, body size; JDK classes only for the limiter
    - _Requirements: 9.1, 9.2, 9.3, 9.4, 9.5, 9.6, 10.1, 10.2_

  - [x] 12.2 Write the guard tests
    - Headers: the exact CSP string, `nosniff`, and `no-referrer` on a 200 page, a 404, a filter-written 413, and a 429
    - `ClientIpResolverTest`: loopback, private, and public peers; several header values; right-most valid entry; malformed entries, ports, brackets, and zone IDs skipped; missing header
    - `RateLimiterTest` with a fixed clock: the limit, `Retry-After` rounding up, rejection not recorded, 60 s expiry, 10,000-client capacity with expired keys removed before LRU eviction
    - MockMvc with a limit of 10: the eleventh `/api/verify` gives 429 with `Retry-After` and an Error_Body; `/api/explain` is counted separately; `/api/translate` is not limited; clients behind a private peer are told apart by `X-Forwarded-For`
    - _Requirements: 9.1, 9.2, 9.3, 9.4, 9.5, 10.1, 10.2_

- [x] 13. README
  - [x] 13.1 Write `README.md`
    - Sections of Requirement 29.1: what Séance is, screenshot and live demo placeholders, quick start (`docker build -t seance .`, `docker run -p 8080:8080 seance`), local development (keeping the `-am` note of task 1.1), the Mermaid pipeline and deployment diagrams, the Supported_Subset and its limits, testing in both tiers, every variable of `deploy/.env.example` (and that `SEANCE_WORK_DIR` is read only by the image entrypoint), the security model of Requirement 29.2, a link to `KIRO_NOTES.md`, and the license
    - _Requirements: 29.1, 29.2, 29.4_

  - [x] 13.2 Check the README and the fresh-clone quick start
    - `ReadmeTest`: the required headings, a Mermaid block, every variable of `.env.example`, the quick-start commands, the `-am` note, and the `KIRO_NOTES.md` link are present
    - Clone the repository into a temporary directory, follow only the quick start, and confirm `GET /` on port 8080 returns the UI; record the result in `KIRO_NOTES.md`
    - _Requirements: 29.1, 29.3, 29.4_

- [x] 14. End-to-end test
  - [x] 14.1 Write the End_To_End_Test
    - `EndToEndTest`, `@Tag("cobc")`, `@SpringBootTest(webEnvironment = RANDOM_PORT)`, real `Verifier` (runtime jar located the test way), an `ExplanationService` backed by an `OpenRouterClient` pointed at the Fake_OpenRouter: for every Bundled_Sample, `/api/translate` gives 200 with non-empty `java`, `/api/verify` with 100 runs gives PASSED, and `/api/explain` gives `status` `"OK"`; one non-sample program explains with `origin` `"model"` through the Fake_OpenRouter
    - Run `scripts/test-in-docker` in the Default_Tier and confirm the `@Tag("cobc")` suite still fits the budget of about 5 minutes
    - _Requirements: 5.1, 5.2, 15.8, 32.3, 32.4_

- [x] 15. Measurements, thorough tier, and project records
  - [x] 15.1 Measure peak memory under two concurrent verifications
    - With the Compose_Stack (locally or on the Target_Host), run two `/api/verify` requests of 50 runs of the largest Bundled_Sample at the same time; record the peak memory and peak PIDs of the `seance` container from `docker stats` in the "Measurements" section of `docs/DEPLOY.md`
    - _Requirements: 23.6, 23.9, 28.4_

  - [x] 15.2 Record the performance measurements
    - On the Target_Host (the user deploys with `docs/DEPLOY.md`; ask the user for access or for the smoke-test output if needed): page load time and static asset size, translate time per Bundled_Sample, verify time with 50 runs per sample, two concurrent 50-run verifications, and the 100-run time of each sample; record them in `docs/DEPLOY.md` and `KIRO_NOTES.md`. If the live host is not available, record local numbers, mark the live ones as pending, and tell the user
    - _Requirements: 28.4, 30.1, 30.2, 30.3, 30.4, 30.5_

  - [x] 15.3 Run both tiers
    - `scripts/test-in-docker` in the Default_Tier, then the Thorough_Tier (`scripts/test-in-docker.sh --thorough` or `scripts/test-in-docker.ps1 -Thorough`); record the duration and results of both in `KIRO_NOTES.md`; any counterexample follows the counterexample rule
    - _Requirements: 31.8, 32.5, 32.6_

  - [x] 15.4 Update the project records
    - `MEMORY.md`, `CHANGELOG.md`, and `KIRO_NOTES.md` with the web app, the deployment, the measurements, and the bugs found; check that `structure.md` and `tech.md` match the code and fix any difference
    - _Requirements: 34.1, 34.2_

- [x] 16. Haunt the Java (Could, last implementation item)
  - **Gate:** start this task only after tasks 1 to 15 are complete and every requirement from 1 to 32 works on the live URL; confirm with the user first. Do not mark it done until the haunt endpoint is deployed and the smoke test passes on the live URL.
  - **Hard constraint:** `/api/haunt` never accepts Java source from the client. The request is only `{ source, runs?, seed? }`; any other field (for example `java`, `javaSource`, `mutant`, even when `null`) gives 400. The server translates the COBOL itself, selects one Mutant with the Seed, and verifies it, with the same guards as `/api/verify`.
  - [x] 16.1 Add the core seam
    - Move `JavaMutator` from `seance-core/src/test/java` to `seance-core/src/main/java/dev/seance/core/verify/`, same package; make the class, `Operator`, `Mutant`, and `mutants(String, Operator)` public; add `all(String)` returning `ARITHMETIC`, then `DECIMAL_LITERAL`, then `COMPARISON` mutants
    - Move the body of `Verifier.verify` into a private method taking a `Function<TranslationResult, String>`; `verify` passes `TranslationResult::javaSource`; add `verifyMutant(cobolSource, options, mutant)` that throws `IllegalArgumentException` unless the mutant is in `JavaMutator.all` of the server's own translation; no public core method takes raw Java text
    - Tests: the existing `Verifier`, `JavaMutatorTest`, and mutation-property suites pass unchanged; `VerifierTest.verifyMutantRejectsForeignMutant` (a foreign mutant throws and the Cobc_Stand_In log is unchanged); move `JavaMutator` to the `verify/` main list in `structure.md`
    - _Requirements: 33.2, 33.3, 33.8_

  - [x] 16.2 Implement `/api/haunt`
    - `RequestReader.rejectUnknownFields(body, {"source", "runs", "seed"})` first, with the field name truncated to 64 characters and control characters escaped; then `source`, `SourceGuard`, `runs`, `seed` (a new random long when absent, returned in `seed`); `Seance.translate`; `JavaMutator.all`; empty → `NothingToHauntException` (422, Verifier not called); mutant index from `new SplittableRandom(seed)`; `verifier.verifyMutant`; BUSY → 429
    - `HauntController` and the `mutation` object (`operator`, 1-based Java `line`, `original`, `mutated`) added to the verify response; `RateLimitFilter` counts `/api/haunt` in the verify bucket
    - Add `POST /api/haunt` to the HTTP API section of `structure.md`
    - _Requirements: 33.2, 33.3, 33.4, 33.5, 33.6, 33.7, 33.8, 33.9_

  - [x] 16.3 Write the haunt tests
    - MockMvc with a mocked `Verifier` and `Mockito.mockStatic(Seance.class)`: `java`, `javaSource`, `mutant`, and `"java": null` give 400 naming the field with no Translator or Verifier call; a program with no mutation site gives 422 without a Verifier call; 413 and bad `runs`/`seed` give the same errors as `/api/verify`; BUSY gives 429; the same source and seed select the same mutant and several seeds reach more than one; haunt and verify requests share one rate-limit bucket
    - `CobcGuardTest`: `/api/haunt` with `CALL "SYSTEM"` gives 422 and zero new Cobc_Call_Log lines; a body with a `java` field gives 400 and zero new lines
    - `HauntIntegrationTest`, `@Tag("cobc")`: haunting a Bundled_Sample returns a `mutation` object and a verdict other than PASSED
    - _Requirements: 33.4, 33.5, 33.6, 33.7, 33.8, 33.9, 33.10_

  - [x] 16.4 Add the UI button, redeploy, and update the records
    - A "Haunt the Java" button in the Verification_Panel sending the editor text, the selected run count, and no Java; the original and mutated Java lines shown side by side above the verdict
    - `StaticAssetsTest`: the button has an accessible name and the haunt request body built in `app.js` holds only `source` and `runs`
    - Run `scripts/test-in-docker` in the Default_Tier, redeploy, run the smoke test on the live URL, and add the haunt endpoint to `CHANGELOG.md`, `KIRO_NOTES.md`, and `MEMORY.md`
    - _Requirements: 33.1, 33.11, 34.1, 34.2_

## Notes

- No task is optional: every test sub-task is required, as the user asked.
- Property placement: Properties 1 and 6 in task 1 (translate endpoint), Property 2 in task 2 (verify guard), Property 3 in task 9 (parser). Property 4 is in task 10 because it sends a real `/api/explain` request through the Test_App, which needs the endpoint; it tests the `ModelList` and `OpenRouterClient` code of task 9. Property 5 is in task 10 with the cache.
- The smoke test is written in task 4 without the explain check and completed in task 10.6.
- Live-host measurements (task 15.2) need the user's VPS; the agent cannot deploy on its own.
- Each task references requirement clauses for traceability; the six properties map one-to-one to property-based tests.

## Task Dependency Graph

```json
{
  "waves": [
    { "id": 0, "tasks": ["1.1"] },
    { "id": 1, "tasks": ["1.2"] },
    { "id": 2, "tasks": ["1.3"] },
    { "id": 3, "tasks": ["1.4"] },
    { "id": 4, "tasks": ["1.5"] },
    { "id": 5, "tasks": ["1.6"] },
    { "id": 6, "tasks": ["1.7"] },
    { "id": 7, "tasks": ["1.8"] },
    { "id": 8, "tasks": ["2.1"] },
    { "id": 9, "tasks": ["2.2", "2.3"] },
    { "id": 10, "tasks": ["2.4"] },
    { "id": 11, "tasks": ["3.1"] },
    { "id": 12, "tasks": ["3.2"] },
    { "id": 13, "tasks": ["3.3"] },
    { "id": 14, "tasks": ["4.1"] },
    { "id": 15, "tasks": ["4.2", "4.3"] },
    { "id": 16, "tasks": ["4.4"] },
    { "id": 17, "tasks": ["4.5"] },
    { "id": 18, "tasks": ["5"] },
    { "id": 19, "tasks": ["6.1"] },
    { "id": 20, "tasks": ["6.2"] },
    { "id": 21, "tasks": ["7.1"] },
    { "id": 22, "tasks": ["7.2"] },
    { "id": 23, "tasks": ["8.1", "8.2"] },
    { "id": 24, "tasks": ["9.1"] },
    { "id": 25, "tasks": ["9.2", "9.4"] },
    { "id": 26, "tasks": ["9.3", "9.5"] },
    { "id": 27, "tasks": ["10.1"] },
    { "id": 28, "tasks": ["10.2", "10.5"] },
    { "id": 29, "tasks": ["10.3", "10.4"] },
    { "id": 30, "tasks": ["10.6"] },
    { "id": 31, "tasks": ["11.1"] },
    { "id": 32, "tasks": ["11.2"] },
    { "id": 33, "tasks": ["12.1"] },
    { "id": 34, "tasks": ["12.2"] },
    { "id": 35, "tasks": ["13.1"] },
    { "id": 36, "tasks": ["13.2"] },
    { "id": 37, "tasks": ["14.1"] },
    { "id": 38, "tasks": ["15.1"] },
    { "id": 39, "tasks": ["15.2"] },
    { "id": 40, "tasks": ["15.3"] },
    { "id": 41, "tasks": ["15.4"] },
    { "id": 42, "tasks": ["16.1"] },
    { "id": 43, "tasks": ["16.2"] },
    { "id": 44, "tasks": ["16.3"] },
    { "id": 45, "tasks": ["16.4"] }
  ]
}
```
