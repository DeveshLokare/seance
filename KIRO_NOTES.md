# Kiro notes

Running log of how Kiro was used to build Séance, for the Kiroween submission write-up.

## Spec-driven development

- **cobol-parser** (`.kiro/specs/cobol-parser`): written requirements-first. The requirements document
  has 22 requirements in EARS form, covering the Maven skeleton, the samples, every stage of the front
  end (normalizer, lexer, PIC parser, AST, parser, validator, printer), error reporting, robustness and
  performance. The design adds an EBNF grammar of the supported subset, the sealed-interface AST, a
  table mapping each error to its stage and exception type, and eight correctness properties for
  jqwik. The task list runs from the build skeleton through the pipeline stages in order, then the
  samples, the validator, the printer, the property tests and the integration tests, with a "full
  build passes" checkpoint after each group. Implementation followed the task order; decisions not
  fixed by the spec are recorded in `MEMORY.md`.

- **java-translator** (`.kiro/specs/java-translator`): ground truth first. The task list starts with a Docker dev image, 44 GnuCOBOL probes and an updated Verified_Table, then the runtime (`CobolNumeric`, `CobolAlphanumeric`, `CobolIO`, `CobolMath`), `NameMapper`, small front-end fixes, `JavaEmitter` by statement group, in-process compilation, the `Seance.translate` facade, 13 jqwik properties and integration tests that replay every probe and sample through the translator. Because every runtime rule was fixed by a probe before code was written, all 44 probes and all 6 samples matched GnuCOBOL on the first translator run.
- **equivalence-checker spec.** The spec (requirements, design, 26 tasks) was written first and implemented in checkpoint-sized chunks, each ending with a full build. The order was: test tiers, the process safety layer (`ProcessLauncher`, `BoundedCapture`, `VerificationContext`: the only code that starts a process), `CobcRunner`, the batch harness in `seance-runtime` (one child JVM, a fresh class loader for every input, length-framed protocol), `JavaRunner`, input generation, `EquivalenceChecker` and the report, the `Verifier` facade with the 2-permit limit, the `Shrinker`, the Docker test runner, and 19 properties in two test tiers (default and `-Pthorough`). What differential testing found: five bugs and one blind spot that no example test had caught (see "Property-based testing: bugs caught"): the parser accepted statement-less `IF`/`ELSE` and `NOT A NOT = B`, the translator dropped the space of a zero-length literal in `DISPLAY`, GnuCOBOL 3.2.0 segfaults on one condition, and the input generator never hit decision thresholds such as `> 100`. Docker also exposed two Linux-only problems (a Windows path in a shell check, zombie processes without `--init`).
- **web-app spec** (.kiro/specs/web-app): implementation started task by task. Task 1.2: `mvn -pl seance-web -am test` passes with no `dev/seance` artifacts in the local Maven repository (nothing installed), so the reactor resolves the Core_Test_Jar from `seance-core/target` (Requirement 1.6). Tasks 1 to 14 were then implemented in order: the API with one Error_Body for every error, the verify endpoint, the production image and Compose/Caddy deployment, the UI (Summon, Java view with line linking, verify panel, explanation panel), the explanation service (parser, free-model list, daily cap, OpenRouter client, cache with single-flight, stored sample explanations), security headers and per-client rate limits, the README, and an end-to-end test that verifies every sample with 100 runs through the real API. Six properties run over real HTTP against an in-process app (jqwik cannot use `@SpringBootTest`), and the Cobc_Stand_In (a shell script named `cobc` that logs its calls) proves on Linux that no rejected program reaches GnuCOBOL.
## Steering

- `cobol-semantics.md` marked uncertain behaviour as **VERIFY**. Running small programs through
  GnuCOBOL 3.2.0 resolved all of them and corrected one expectation: numeric DISPLAY includes the
  decimal point (`012.50`), not the bare digits (`01250`) the steering file had predicted. Because the
  steering file says GnuCOBOL wins, the fix went into steering before any translator code existed.
- The java-translator spec put the GnuCOBOL check first: 40 probes in `verification/`, run in a Docker
  image with GnuCOBOL 3.2.0 (the spec guessed 3.1.2). The run changed these rules in
  `cobol-semantics.md` before any runtime code was written:
  - ACCEPT keeps a `\r` before `\n` on Linux (the Windows build strips it), cuts the line to the field
    length first, drops spaces, commas and `\r` from numeric text, and `4.5x` into a 3-digit field is 4,
    not 0.
  - `ADD P TO P Q` re-reads the addend for each receiving field (design expected one sum).
  - Unary minus binds tighter than `**`: `- X ** 2` is `(-X) ** 2`. The parser had it the other way.
  - Integer literal to integer literal power is folded by cobc in signed 64-bit arithmetic that wraps.
  - `PERFORM n TIMES` with a decimal count and `VALUE -1` on an unsigned item are cobc errors; too-long
    VALUE clauses are accepted (warning) and truncated.
  - Division by zero inside a condition has no simple rule (`1 / Z > 0` is true, `1 / Z * -1 < 0` is
    false). This was raised with the user instead of guessed. Decision: the Validator rejects a division
    in a condition unless the divisor is a single non-zero literal, with a message that suggests computing
    the value into a field first. Four probes and a `@Tag("cobc")` test document the inconsistency.

- equivalence-checker spec: `tech.md` Testing rules already describe the two test tiers, the 5-minute budget and the thorough commands (checked against the build in task 1.1, no change needed). `cobol-semantics.md` already holds the fraction-only ACCEPT rule (empty line for every `PIC V9(d)` / `PIC SV9(d)` target, stored as zero, T6). `structure.md` lists the tier helpers `Tier`, `@TieredTries`, `TieredTriesHook`.
- equivalence-checker spec: `tech.md` now says the 5 s timeout applies to each run inside a batch child JVM, and the child's lifetime is bounded by its runs plus one start-up allowance (a batch child cannot live only 5 s).
- web-app spec, task 1.1: `tech.md` Commands gained the `mvn -pl seance-web -am …` note; `structure.md` test helpers gained the Core_Test_Jar.
- web-app spec, tasks 1.4, 2.1 and 10.1: `structure.md` HTTP API section now has the full translate, verify, explain and health shapes (supersets of the old ones), the Error_Body rule, and the `api/`, `service/`, `config/`, `guard/` packages.
- web-app spec, task 9.1: `tech.md` says "Explanation unavailable" (was "Explanations unavailable"), that stored sample explanations and the cache are checked before the NoOp service, and that only `:free` models are allowed; `structure.md` lists `ExplanationRequest` and `ExplanationResult`.
## Hooks

## Property-based testing: bugs caught

- java-translator P2 (store oracle): the first run found a bug in the test oracle, not the runtime.
  `ReferenceStore` kept a fraction digit as an integer digit when the PIC had no integer digits
  (`0.5` into `V9` gave `5.5`). Fixed with the `@Example` `zeroIntegerDigitsKeepsOnlyTheFraction`.
- None in cobol-parser. All eight cobol-parser properties passed on their first run. The bugs found while building
  the parser were caught earlier by the example tests (for example, OR's right operand skipping the AND
  level, and a level-77 item being closed before its subordinate entry was rejected).

- equivalence-checker, first full Docker run (Linux): `ProcessLauncher` did not recognise `C:\Windows\System32\cmd.EXE` as a shell when running on Linux (`Path.getFileName` only splits on the host's separator). Fixed by splitting on both separators; the existing `shellsAndBatchFilesAreRejected` test is the regression test.
- equivalence-checker, same run: `killTree` tests and `JavaRunnerTest` timed out in the container because processes the tests kill stay as zombies when PID 1 does not reap them. `scripts/test-in-docker.*` now pass `docker run --init`. The production `Dockerfile` must do the same (`--init` or `tini`).
- equivalence-checker Property 16 (comparison): the spec says `normalize` is idempotent, but it replaces each CR LF pair once, so `"a\r\r\nb"` becomes `"a\r\nb"` and a second pass gives `"a\nb"`. The requirement text (a single replacement of every CR LF pair) is right and both sides use the same function, so the property now asserts idempotence only for outputs without a doubled CR, and the `@Example` `aDoubledCarriageReturnLosesOnlyTheCrLfPair` pins the single-pass behaviour.
- equivalence-checker Property 8 (harness isolation): the property found that `JavaSession`'s watchdog killed a Batch_Child that sat idle between two uses (its budget was start-up plus T per run). The watchdog is now a per-run backstop (start-up, then each run's deadline) and an idle child has no deadline. `JavaRunnerTest.aPauseBetweenRunsLongerThanTheTimeoutKeepsTheChild` is the regression test. This relaxes Requirement 8.8 for pauses between runs; a stuck run is still killed.
- equivalence-checker Property 13 (shrinking): with a monotone predicate whose threshold is close to the start, the greedy search can only take "one unit closer to zero" steps at the end, so on a wide PIC it runs until the 5 s budget ends. That is allowed (the budget bounds it), so the property asserts validity, the measure and the predicate, not that the search finished early.
- equivalence-checker Property 2 (generated programs match GnuCOBOL), first real bug: Séance accepted an `IF` with no statement and an empty `ELSE`, which GnuCOBOL rejects (`syntax error, unexpected END-IF`, `IF without imperative statement`). Probed with `cobc -x`: an empty THEN is accepted only in front of an ELSE that has statements. Fixed in `ProcedureParser.parseIf` (ParseException at the IF or the ELSE) with `EmptyIfBranchTest` as the regression test; the program generator no longer builds such an IF. Row N23 added to the Verified table.
- equivalence-checker Property 2, second finding: GnuCOBOL 3.2.0 segfaults while compiling `IF NOT ZERO >= S ** 0` (Windows MSYS2 build and the Linux image alike; `IF ZERO >= S ** 0` and `COMPUTE R = S ** 0` compile). A compiler crash says nothing about the program, so it is now `Preparation.CompilerCrashed` and an INCONCLUSIVE verdict instead of FAILED "GnuCOBOL rejected the program". This deviates from Decision 4 for crashes only. Row N24 added.
- equivalence-checker Property 3 (mutation): none of the 9 `CobolMath.decimal` mutants of grade-calculator was detected. The thresholds in its conditions (`> 100`, `>= 90`) only matter at the threshold value, and a uniform draw from 0 to 999 hits 101 rarely. `InputGenerator` now adds every numeric constant of the program's conditions (at most 16) and its two neighbours at the target's unit to the boundary set (`InputSchema.constants`). `aThresholdMutantOfGradeCalculatorIsDetected` is the regression test. The golden hash of tax-calculator changed; the others did not.
- equivalence-checker Property 2, third finding: GnuCOBOL rejects a NOT in front of a condition that has its own NOT (`NOT A NOT = B`, `NOT A IS NOT NEGATIVE`: "invalid expression: boolean expected with logical operator"); `NOT (A NOT = B)` compiles. Two fixes: `CobolPrinter` now writes the parentheses, and `ExpressionParser.notCond` rejects the unparenthesized form. Regression tests: `DoubleNegationTest` and `PrinterNegationTest`. Row N25 added to the Verified table.
- equivalence-checker Property 2, fourth finding (translator): `DISPLAY X ''` printed nothing for the zero-length literal, but GnuCOBOL assumes a single space (`A '' B` shows `A B`; `MOVE '' TO X` and `X = ''` already agree because of space padding). Found by the differential run in Docker (seed 390653373301721505), reproduced as probe `N26-empty-literal` recorded with the Linux image, fixed in `JavaEmitter.display`. `ProbeTranslationTest` is the regression test.
- web-app, Docker smoke test: one 50-run verification of compound-interest came back INCONCLUSIVE with 0 runs (`GnuCOBOL did not finish compiling within 5 s`) while a second container was starting on the same Docker Desktop VM; the same seed passed at once afterwards (cobc normally takes 250 to 700 ms). Not a code bug: the 5 s limit from `tech.md` held and the verdict said so. Worth watching on the 2-vCPU VPS.
- web-app, design deviation: the production image runs the JVM under `tini` (apt package) as PID 1, because `MEMORY.md` records that killed child processes become zombies without an init process (`--init` in `test-in-docker`). The design's `exec java` entrypoint alone would leave the JVM as PID 1 without reaping grandchildren.
- No jqwik counterexample in the web-app properties so far (Properties 1 to 6, default tier).
- First GitHub Actions run (Linux runner): equivalence-checker Property 2 failed once with `outcome TIMEOUT vs COMPLETED` on 3 runs of a generated program that finishes instantly locally (the re-run passed). The 5 s per-run limit was also the cobc compile limit, the Java compile had no limit at all, and the busy runner pushed runs past 5 s. Fix: a separate compile timeout (`SEANCE_COMPILE_TIMEOUT`, default 30 s) for cobc and the in-process Java compile; the server keeps 5 s per run; the properties that run real programs use 20 s per run (`VerifySupport.PROPERTY_RUN_TIMEOUT`). Regression tests: `EquivalenceCheckerTest.compilersGetTheCompileTimeoutAndRunsGetThePerRunTimeout`, `JavaCompilationTest.aCompileThatOutlivesItsTimeoutIsAbandonedAndDeletesItsDirectory`, and `aCompileLongerThanTheCompileTimeoutIsTimedOut` in `JavaRunnerTest` and `CobcRunnerTest`.
- Same run: `ExplainServiceTest` asserted a phrase of the AI-written payroll explanation ("time and a half") that the stored file no longer contained. Tests must not depend on model wording, so the test now compares the whole response with `samples/payroll.explain.json` read from disk.
## MCP

## Performance of verification

Measured with `scripts\test-in-docker.ps1 -Cpus 1 -MavenArgs '-pl','seance-core','-am','-Dtest=VerifierPerformanceTest','-Dsurefire.failIfNoSpecifiedTests=false'` (Docker image `seance-test`, one CPU, 100 runs per sample, Seed 2024). The success criterion is under 30 s per sample.

| Sample | Total ms | cobc compile ms | javac ms | COBOL runs ms | Java runs ms |
|---|---|---|---|---|---|
| compound-interest | 5283 | 1297 | 2589 | 1472 | 1610 |
| grade-calculator | 2583 | 602 | 605 | 1607 | 1354 |
| payroll | 2500 | 663 | 682 | 1260 | 1339 |
| savings-goal | 2681 | 700 | 557 | 1328 | 1430 |
| simple-interest | 2623 | 624 | 701 | 1340 | 1515 |
| tax-calculator | 2791 | 720 | 607 | 1411 | 1770 |

The slowest is the first sample, which also warms up javac in a fresh JVM. Every sample finishes in under 6 s, so none of the optimizations in the design (warm javac, AppCDS, parallel COBOL processes) is needed.

## Default-tier budget

`scripts\test-in-docker.ps1` (default tier, no CPU limit, `mvn -q clean verify` in the `seance-test` image, dependencies cached in the `seance-m2` volume): **3 min 29 s**, 0 failures, with all 19 properties and `VerifierPerformanceTest`. A later run of the same build took 4 min 15 s (the PC was busy), so there is little headroom on a slow machine. The budget is 5 minutes, so the try counts of the design stay as they are (Property 12 at 3, 11 at 5, 5 and 1 at 3, 2 at 10, Property 3 with 18 exhaustive pairs). On Windows the mutation property alone takes about 5 minutes, because starting a process is slow there; the Docker run is the reference.

## Thorough tier (equivalence-checker)

`scripts\test-in-docker.ps1 -Thorough` (`mvn -q clean verify -Pthorough` in the `seance-test` image, no CPU limit): **31 min 52 s**, exit status 0, no counterexample. Tries per property: 100 for every equivalence-checker property (frames 14 and 15, schema 18, lines 6, determinism 4, ACCEPT fidelity 7, numeric domain 19, comparison 16, verdicts 17, shrink candidates 13, harness isolation 8, timeouts 9, output cap 10, samples 1, differential 2, shrunk mutants 12, determinism of reports 5, cleanup 11); Property 3 ran its 18 exhaustive (sample, operator) pairs and verified every mutant of each pair. Properties of the earlier specs keep their own counts (up to 1000).

## Web app (web-app spec)

- Production image: 705 MB (`eclipse-temurin:21-jdk` + `gnucobol3` 3.2.0 + curl + tini). The base image is now Ubuntu 26.04 (`resolute`); `gnucobol3` there is still 3.2.0.
- Smoke test (`scripts/smoke-test.ps1` and `.sh`) against the read-only container on Docker Desktop: health 0.2 s, samples under 0.1 s, translate 0.03 to 0.8 s, verify 50 runs 0.8 to 6 s, explain (stored sample explanation) under 0.5 s; both scripts pass.
- Two concurrent 50-run verifications of tax-calculator under the Compose limits: both PASSED in 3.2 s; peak 339 MiB and 82 PIDs (of 3 GB and 256). Per-sample 100-run verifications: 0.9 to 2.1 s. Details and the pending live numbers are in `docs/DEPLOY.md`.
- Default tier in Docker (`scripts\test-in-docker.ps1`): 251 s, 0 failures, including the end-to-end test (all six samples PASSED 100 runs, about 1 s each) and the Cobc_Stand_In guard tests (7 tests and Property 2, run and not skipped on Linux; Property 2 drew 13 accepted and 7 rejected programs).
- Thorough tier in Docker (`scripts\test-in-docker.ps1 -Thorough`): **30 min 27 s**, exit status 0, no counterexample. The six web-app properties ran 100 tries each (Property 2 drew 36 accepted and 64 rejected programs, every rejected one with zero Cobc_Call_Log lines).
- Quick start (task 13.2): the repository has no commits yet, so it cannot be cloned; instead `docker build -t seance .` from the working tree (`.dockerignore` keeps `target/` and `.git/` out) and plain `docker run -p 8080:8080 seance` served the UI on port 8080 with the CSP header. Headless Edge loaded the page under that CSP: the sample list (6 entries) and the first sample with its line gutter rendered. Summon, Verify and line linking were not exercised in a browser.

## CI/CD (GitHub Actions)
- `ci.yml` (push and pull request to `main`) runs the same tiers as local development. Job `fast` is the command of the `fast-tests-on-translator-change` hook, widened to all modules (`mvn -q clean verify -DexcludedGroups=cobc,slow`), so CI repeats on every push what the hook runs on every save. Job `cobc` runs `scripts/test-in-docker.sh` in the default tier through the reusable `docker-tests.yml`, so every `@Tag("cobc")` test runs on Linux, including the CR probes (skipped on Windows) and the Cobc_Stand_In guard tests. Job `image` builds the production `Dockerfile` without pushing it.
- `thorough.yml` (weekly and on demand) calls `docker-tests.yml` with `--thorough`: the 100-try tier, 90-minute limit. Locally it took about 30 minutes per spec.
- `deploy.yml` runs after a successful CI run for a push to `main`, only when the variable `DEPLOY_ENABLED` is `true`. It uses SSH with a dedicated key and a pinned host key, runs `git reset --hard origin/main` and `docker compose up -d --build` on the VPS, then `scripts/smoke-test.sh` from the runner. The OpenRouter key stays in `deploy/.env` on the server and is never a GitHub secret.
- Found while publishing: the shell scripts were committed from Windows with mode 100644, so `scripts/test-in-docker.sh` would not have run on Linux. They are now 100755.
- `deploy.yml` deploys one exact commit: `github.event.workflow_run.head_sha` after CI, `github.sha` for a manual run, with `git reset --hard <sha>` on the server, so a queued deploy never builds a newer `main` that CI has not finished testing.
- Actions moved to their Node 24 majors: `checkout@v7`, `setup-java@v6`, `cache@v6`, `upload-artifact@v7`, `setup-buildx-action@v4`, `build-push-action@v7`.
- Default tier in Docker after the timeout change (`scripts\test-in-docker.ps1`, local, no CPU limit): 261 s, 0 failures, inside the 5-minute budget with the 20 s per-run timeout in the properties.
- Live deployment (`https://200.97.177.16.sslip.io`, task 15.2): both smoke tests pass. Translate 47 to 98 ms and verify 0.5 to 0.8 s per sample (50 and 100 runs), all PASSED; two concurrent 50-run verifications of tax-calculator 1.2 s for the pair. Static assets 37,961 bytes, gzip from Caddy. HTTP redirects to HTTPS; security headers, Caddy's 413 for a 70 KB body, and 422 for `CALL "SYSTEM"` confirmed. Pending: peak memory and PIDs on the VPS (`docker stats`) and the browser page-load time.
- Live, from the user: page load 596 ms (DevTools, private window; target 3 s). `docker stats` taken while idle: `seance` 266.8 MiB of 3 GiB and 37 PIDs, `caddy` 12.7 MiB and 8 PIDs. The peak during two concurrent verifications is still to be captured on the VPS (local peak: 339 MiB, 82 PIDs).
- Live peak during three back-to-back pairs of concurrent 50-run verifications of tax-calculator (run on the VPS, `docker stats` sampled 30 times): **303 MiB of 3 GiB and 67 of 256 PIDs** (idle: 266.8 MiB, 37 PIDs). All six requests returned 200 in 0.67 to 0.81 s. The memory and PID limits leave a wide margin; `pids_limit: 256` and Tomcat's 32 threads need no change.
- Haunt the Java (task 16): `JavaMutator` moved to main code and `Verifier.verifyMutant` added; the existing `verify` now delegates to the same private method, and the existing Verifier, mutator and mutation-property suites pass unchanged. The hard constraint (no Java from the client) holds at two levels: `/api/haunt` rejects every field other than `source`, `runs` and `seed` before translating (even `"java": null`), and no public core method takes Java text (`verifyMutant` throws for a mutant that is not in `JavaMutator.all` of the server's translation, before any process starts). The integration test picks, from the seed, the mutant that changes gross pay in payroll (`add` to `subtract`), so its FAILED verdict is deterministic. Default tier in Docker afterwards: 335 s, 0 failures (up from 251 s with the new tests and the 20 s property runs of commit a78c142).
- Haunt the Java deployed: commit 82db31e passed CI and the deploy workflow (about 4 minutes from push to live). On the live site a haunt of payroll changed `CobolMath.decimal("1.5")` to `"1.6"` in the overtime rate (Java line 68) and verification reported FAILED; a request with a `java` field got 400 naming the field; both smoke tests pass.

- Test cases view: `VerificationReport.runRecords()` keeps every run (input, outcome, outputs cut to 100 lines and 4 KB, about 1 MB in total), `/api/verify` returns it and the verification panel lists it behind a collapsed toggle. The checker's control flow is unchanged: the records are added in the same `record` step that updates the counts, so the counts and the list cannot disagree. Two design points: `withoutTimings()` now also zeroes the per-run times, or the existing "reports are deterministic" property would have failed; and each record carries the `comparison` (MATCH / MISMATCH / INCONCLUSIVE) next to the user-facing outcome, because a TIMEOUT can be counted as a mismatch (one side timed out) or as inconclusive (both did). New property `RunRecordProperties` (generated programs, any seed: records match the summary counts and the generator's inputs in order) took about 66 s in Docker at 10 tries, so its default tier is 5 tries. Default tier in Docker with 10 tries: 496 s, 0 failures (335 s before; part of the difference is machine load, part is the new property).
