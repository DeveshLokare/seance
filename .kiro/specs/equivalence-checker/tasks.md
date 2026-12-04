# Implementation Plan: equivalence-checker

## Overview

The plan follows the design and the user's ordering. It starts with the test-tier infrastructure, which is small and test-only, so that every property written later can use `@TieredTries`. It then builds the process safety layer and the `CobcRunner`, the batch harness in `seance-runtime`, the `JavaRunner`, the `InputGenerator` (with the fraction-only empty-line rule and the program-generator change), the `EquivalenceChecker` and `VerificationReport`, the `Seance.verify` facade with the 2-permit semaphore, and the `Shrinker`. After that come the Docker test runner, one task per correctness property (Properties 1 to 19), the performance check and the default-tier budget check, one thorough-tier run, and the final notes. Implementation language: Java 21, as in the design.

Rules for every task:

- **Completion.** A task is complete only when the Fast_Test_Command `mvn test -DexcludedGroups=cobc` passes in the Default_Tier. On this machine Maven is called by its full path (`MEMORY.md`).
- **Tasks that touch cobc.** Such a task must also pass its `@Tag("cobc")` tests:
  - Before task 14 (which creates `scripts/test-in-docker`), run them locally with the MSYS2 `cobc.exe` (`mvn -q clean verify`, or the affected test classes with `-pl seance-core -am -Dtest=...`), or through the existing `scripts/cobc-run.*` where a single program has to be checked on Linux. Checkpoint 15 then re-runs everything in Docker.
  - From task 15 on, a task that touches cobc is complete only when `scripts/test-in-docker` passes in the Default_Tier.
- **Tests are required.** No task or sub-task is optional. Every `@Tag("cobc")` test calls `CobcAvailability.assumeCobc()` first.
- **Counterexample rule.** When a jqwik property finds a counterexample, first add it as a plain `@Example` regression test in the same `*Properties` class, then fix the code, then add a one-line entry to `KIRO_NOTES.md` under "Property-based testing: bugs caught".
- **Parser and translator changes.** The Front_End, Validator, Translator and Runtime change only to fix bugs this spec uncovers. Each fix needs, in order: a plain `@Example` (or `@Test`) regression test, the fix, a one-line `KIRO_NOTES.md` entry and a `CHANGELOG.md` entry. The `cobol-parser` and `java-translator` suites must keep passing. A bug that needs a Supported_Subset extension or a `product.md` non-goal is raised with the user and not fixed.
- **Documentation.** A task that adds a class, script or folder that `structure.md` does not list adds it there in the same task. Steering changes are logged in `KIRO_NOTES.md` under "Steering".
- **Design decisions for review** follow the design's proposed resolutions. Report determinism compares `shrunk` only when neither report hit the budget. Pairs with no mutation site are reported, not failed. The 64 KB cap applies per Result_Frame. Partial COBOL stdout is kept on TIMEOUT. A successful cobc status is cached. Property 3 runs 18 exhaustive pairs in both tiers. Existing properties with more than 100 tries are unchanged. The performance test stays in the default run. Property 3 uses a zero Shrink_Budget.

## Tasks

- [x] 1. Test-tier infrastructure
  - [x] 1.1 Add the tier selection to the build and the tier helpers
    - Root `pom.xml`: property `seance.thorough` = `false`; in the `maven-surefire-plugin` configuration under `pluginManagement`, `systemPropertyVariables` passing `seance.thorough`; profile `thorough` setting `seance.thorough` to `true`
    - In `seance-core/src/test/java/dev/seance/core/`: enum `Tier` (`current()`, `isThorough()`, `tries(int)`, `THOROUGH_TRIES = 100`), annotation `@TieredTries` (carrying `@AddLifecycleHook(TieredTriesHook.class)`), and `TieredTriesHook` (an `AroundPropertyHook` that sets `PropertyAttributes.setTries`, and throws `JqwikException` naming the method for a value outside 1 to 100 or for a combination with `@Property(tries = …)`)
    - Add `Tier`, `TieredTries` and `TieredTriesHook` to `structure.md`
    - _Requirements: 26.1, 26.6, 26.7, 26.8, 24.5_

  - [x] 1.2 Write the tier tests
    - `TierTest`: `seance.thorough` unset, `false`, `TRUE` and `yes` map to the right tier and tries
    - `TieredTriesProperties`: one `@Property @TieredTries(7)` counting its tries in a static counter, plus an `@AfterContainer` check that the count equals `Tier.current().tries(7)`. Run it once with the Fast_Test_Command and once with `-Pthorough` to show the hook works in jqwik 1.9.2 in both tiers
    - `ThoroughProfileTest`: reads the root `pom.xml` with the JDK DOM parser and checks the `thorough` profile and the Surefire system property
    - _Requirements: 26.1, 26.4, 26.6, 26.7, 26.8_

  - [x] 1.3 Check and log the steering changes already made
    - Confirm that the "Testing rules" in `tech.md` still describe both tiers, the Cobc_Suite_Budget and the thorough commands as built in 1.1; correct the text if it differs
    - Add `KIRO_NOTES.md` "Steering" entries for the earlier edits to the `tech.md` Testing rules (two tiers) and to the `cobol-semantics.md` fraction-only ACCEPT rule (the empty line for every Fraction_Only_Target), plus any correction made here
    - _Requirements: 26.9, 24.9_

- [x] 2. Process safety layer and shared verify types
  - [x] 2.1 Add logging and the shared types
    - `seance-core/pom.xml`: `org.slf4j:slf4j-api` at compile scope and `org.slf4j:slf4j-simple` at test scope (versions from the Spring Boot BOM); `src/test/resources/simplelogger.properties` at level `warn`
    - In `dev.seance.core.verify`: `OutcomeKind`, `RunOutcome` (stdout as ISO-8859-1 text), `TestInput` (`stdinBytes()` with `\n` only, `fromStdinBytes`), sealed `Preparation` (`Ready`, `Rejected`, `TimedOut`, `Unavailable`), `RunSession`, `HarnessUnavailableException`
    - `TestInputTest`: `stdinBytes` never contains `\r`, empty lines, ISO-8859-1 bytes 0x80 to 0xFF, and a round trip through `fromStdinBytes`
    - _Requirements: 11.6, 19.8_

  - [x] 2.2 Implement `ProcessLauncher`, `BoundedCapture` and `VerificationContext`
    - `ProcessLauncher.start`: `new ProcessBuilder(List.copyOf(command))`; rejects a shell or command interpreter and a first element ending in `.bat` or `.cmd` with `IllegalArgumentException`; asserts that the working directory comes from `ctx.newDirectory`; inherits the environment and applies changes and removals; records process and pid in the context
    - `ProcessLauncher.killTree`: snapshot descendants, kill the root, kill the snapshot (collecting late children), wait at most 2 s together, WARN for survivors, register every pid seen
    - `BoundedCapture`: 8 KB chunks, a cap of `OUTPUT_CAP = 64 * 1024`, overflow only past 65,536 bytes, `onOverflow` called once, keeps reading and discarding until EOF
    - `VerificationContext`: temp root `seance-verify-XXXX`, `newDirectory`, `register`, a daemon I/O pool `seance-verify-io-N`, `startedPids`, `createdDirectories`. `close()` kills leftovers, closes resources, deletes deepest first with a retry every 50 ms for up to 2 s, then shuts down the pool
    - Tests: `ProcessLauncherTest` (an argument with spaces, quotes and `;` reaches a Java child unchanged; `.bat`, `.cmd` and shell names rejected; working directory rule; environment removal; `killTree` kills a Java child and its Java grandchild); `BoundedCaptureTest` (65,536 bytes is no overflow and 65,537 is; one callback; reading continues); `VerificationContextTest` (nested deletion; a delete that fails twice through an injected file-system fake; resources closed on exception)
    - _Requirements: 2.1, 2.2, 2.3, 2.4, 2.7, 2.8, 2.9_

  - [x] 2.3 Add `VerifyArchitectureTest`
    - Source scan of `dev.seance.core.verify`: no `System.out` or `System.err`; no `ClassLoader`, `defineClass`, `URLClassLoader` or `Runtime.exec`; `ProcessBuilder` only in `ProcessLauncher`; no `cmd.exe`, `/c` or `sh -c` string literal; no jqwik import in main code
    - Add the `verify/` classes created so far to `structure.md`
    - _Requirements: 2.1, 2.10, 10.6, 19.8, 24.5_

- [x] 3. CobcRunner
  - [x] 3.1 Implement `CobcLookup`
    - Pure PATH lookup with an injected `osName`: split on `File.pathSeparator`, skip blank or malformed entries, PATH order across directories, candidates `cobc` on Linux (regular and executable) and `cobc.exe`, `cobc`, `cobc.bat`, `cobc.cmd` on Windows; the first file found decides `Found`, `BatchWrapper` or `NotFound`; `BATCH_WRAPPER_MESSAGE` with the exact text
    - `CobcLookupTest` with temp directories as PATH, every case on every OS: Windows order within a directory, PATH order, `cobc.cmd` in an earlier directory than `cobc.exe` gives `BatchWrapper`, Linux ignores `cobc.exe` and `cobc.bat`, blank and malformed entries skipped
    - _Requirements: 3.1, 3.7_

  - [x] 3.2 Implement `CobcRunner.status` and `CobcStatus`
    - Constructors with and without a lookup PATH plus the package-private test constructor; `BatchWrapper` gives the exact message with no process started; `NotFound` gives "cobc was not found on PATH"; `Found` runs `[<absolute path>, "--version"]` directly in a fresh directory with the 5 s timeout and the caps; reasons for start failure, non-zero exit, timeout and a version that does not match `^cobc \(GnuCOBOL\) 3\.\d+`; `message` is "GnuCOBOL not available: " + reason except for the batch wrapper; success memoized under a lock (single flight), failures not cached
    - `CobcRunnerTest` (no cobc needed): PATH without cobc gives unavailable with the reason; a `cobc.bat` first on PATH gives the exact message and zero starts (counting launcher); a fake `cobc` script printing `cobc (GnuCOBOL) 2.2.0` gives "3.x is required" (Linux only, skipped on Windows); success cached and failure not cached; `.exe` naming on Windows
    - _Requirements: 3.2, 3.3, 3.4, 3.5, 3.7, 3.8, 15.4, 15.6, 24.2_

  - [x] 3.3 Implement `CobcRunner.prepare` and `CobolSession.run`
    - `prepare`: write `prog.cbl` as UTF-8 into `ctx.newDirectory("cobc-")`; run `[cobcPath, "-x", "-o", "prog", "prog.cbl"]` with the inherited environment plus `TMPDIR`, `TMP`, `TEMP` set to the directory; give `TimedOut` (process tree killed) on timeout, `Rejected` with stderr + stdout cut to 64 KB on failure or a missing executable, otherwise `Ready(CobolSession)` with `prog` or `prog.exe`
    - `CobolSession.run`: a fresh `run-` directory per input; a stdin writer on the I/O pool that ignores write errors; stdout `BoundedCapture` with `onOverflow = killTree`; stderr capture; classify `OUTPUT_LIMIT`, `TIMEOUT` (partial stdout kept), `COMPLETED` or `CRASHED`; stdout stored unchanged; a start failure throws `HarnessUnavailableException` "the compiled COBOL program could not be started"
    - `CobcRunnerTest` `@Tag("cobc")` cases: version starts with `cobc (GnuCOBOL) 3.`; compile once and run three inputs; a rejected program gives diagnostics; `COMPLETED` and `CRASHED` classification; a program with no ACCEPT given 100 KB of stdin completes
    - Touches cobc: run the cobc tests locally as stated in the rules
    - _Requirements: 2.2, 2.3, 2.4, 2.5, 2.9, 3.6, 3.8, 4.1, 4.2, 4.3, 5.1, 5.2, 5.3, 5.4, 5.5, 5.6, 23.12_

- [x] 4. Checkpoint: process layer and CobcRunner
  - Ensure all tests pass, ask the user if questions arise.

- [x] 5. Batch harness in seance-runtime
  - [x] 5.1 Implement `HarnessProtocol`
    - In `seance-runtime` (`java.*` only): frames `'H'`, `'I'`, `'R'` with a 1-byte type and a 4-byte big-endian length; Ready payload `SEANCE-HARNESS` + version 1; Input limit 16 MiB; Result layout kind, flags (bit 0 `EXIT_AFTER`), stdout length 0 to 65,536, stdout, diagnostic length 0 to 1,024, diagnostic (UTF-8), total limit 66,568; `ProtocolException` for every malformed case of the design; EOF at a frame boundary is a clean end; test helpers `writeInput` and `readResult`
    - `HarnessProtocolTest`: golden bytes for each frame type, and each malformed case (truncation, unknown type, wrong direction, negative or oversized length, bad magic or version, unknown kind, inner lengths that do not add up)
    - _Requirements: 6.1, 7.1, 7.2, 7.5_

  - [x] 5.2 Implement `BatchHarness`, `RunClassLoader` and `CappedOutputStream`
    - Start-up: keep the real stdout and stdin, redirect `System.out` to `System.err` and `System.in` to an empty stream, read the program class bytes from `args[0]` and the runtime class bytes from the harness's own code source (jar or directory) without the harness classes, send the Ready_Frame
    - Per Input_Frame: a new `RunClassLoader` whose parent is the platform loader, a `CappedOutputStream(65,536)`, `CobolIO.bind` and `main` through reflection, kind from `limitReached` or the thrown cause, `EXIT_AFTER` for a `VirtualMachineError`, the Result_Frame, then drop every reference
    - Exit statuses 0 (EOF at a frame boundary), 1 (after `VirtualMachineError`), 2 (bad arguments or unreadable classes), 3 (protocol error); diagnostics on stderr only; `NameMapper.RESERVED_TYPES` unchanged
    - `BatchHarnessTest` (runtime module, hand-written test programs that use the runtime, compiled into a temp class directory): Ready first; two runs of a counter program both print 1; `StopRun` gives `COMPLETED`; a thrown exception gives `CRASHED` with its class name and partial output; the output cap; `OutOfMemoryError` sends a frame with `EXIT_AFTER` and exits 1; EOF exits 0; a stray `System.out.println` does not reach the frame stream
    - Add the new runtime classes to `structure.md`
    - _Requirements: 6.1, 6.2, 6.3, 6.4, 6.5, 6.6, 6.7, 6.8, 6.9, 6.10, 24.5_

  - [x] 5.3 Implement `HarnessFrames` (parent side) and extend the architecture test
    - `HarnessFrames` in `dev.seance.core.verify`: `writeInput`, `read` returning `Ready`, `Result` or `Eof`, the same limits and `ProtocolException` cases as `HarnessProtocol`, test helpers `writeReady`, `writeResult`, `readInput`
    - `HarnessFramesTest`: the same golden bytes as `HarnessProtocolTest` and every malformed case
    - `VerifyArchitectureTest`: `BatchHarness`, `HarnessProtocol`, `RunClassLoader` and `CappedOutputStream` import only `java.*`
    - _Requirements: 6.1, 7.1, 7.2, 7.5_

- [x] 6. JavaRunner
  - [x] 6.1 Implement `JavaRunner.prepare` and the Batch_Child launch
    - `prepare`: `Unavailable("A JDK is required to verify (javax.tools.JavaCompiler is unavailable)")` when there is no system compiler; otherwise `JavaCompilation.compile` exactly once against the Runtime_Entry, the result registered with the context, `Rejected("The generated Java did not compile", "line:column message" lines)` on errors
    - Batch_Child command from `java.home`: `-Xmx64m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:-UsePerfData -Xshare:auto -Djava.io.tmpdir=<child dir> -cp <Runtime_Entry> dev.seance.runtime.BatchHarness <classes dir> <className>`, working directory `ctx.newDirectory("jvm-")`, environment without `JAVA_TOOL_OPTIONS`, `JDK_JAVA_OPTIONS` and `_JAVA_OPTIONS`; a reader thread turning stdout into a frame queue; a stderr `BoundedCapture` logged at DEBUG
    - `JavaRunnerTest` part 1: compile once for several runs; a javac error gives `Rejected`; `-Xmx64m` and the removed variables on the command line (launcher spy); the harness class missing from the classpath gives `UNAVAILABLE`
    - _Requirements: 2.1, 2.2, 2.4, 2.6, 8.1, 8.2, 8.10, 8.11, 9.2_

  - [x] 6.2 Implement the `JavaSession` run state machine, watchdog and close
    - Start a child when none is alive and wait for the Ready_Frame within `T` outside the run's clock; start the run's clock when the Input_Frame is handed to the writer; one frame at a time
    - Result → outcome (with `EXIT_AFTER`, wait up to 1 s, then kill the tree and drop the child); nothing within `T` → kill the tree, `TIMEOUT` with empty stdout; `Eof` or `ProtocolException` → kill the tree, `CRASHED` with empty stdout, new child next time; two children in a row that end by themselves without a Result → `HarnessUnavailableException` "the Java harness could not be started"; a timeout kill does not count toward that limit
    - Watchdog on the I/O pool: kill the child when `now > startTime + T × (1 + framesSent)`; `close()` closes stdin, waits up to `min(T, watchdog deadline − now)`, then kills the tree
    - `JavaRunnerTest` part 2: a looping input gives `TIMEOUT`, then the next input gives `COMPLETED` in a new child; a child killed from outside mid-run gives `CRASHED` and a restart; a looping program on every input gives `TIMEOUT` runs, not `UNAVAILABLE`
    - _Requirements: 2.3, 7.5, 8.3, 8.4, 8.5, 8.6, 8.7, 8.8, 8.9_

  - [x] 6.3 Record the per-run timeout rule in the steering
    - Add to the "Executing untrusted code" section of `tech.md`: the 5 s timeout applies to each Run inside a Batch_Child, and the Batch_Child's lifetime is bounded by its Runs plus start-up
    - Add the change to `KIRO_NOTES.md` under "Steering", and the JavaRunner classes to `structure.md`
    - _Requirements: 24.5, 24.6, 24.9_

- [x] 7. Checkpoint: harness and JavaRunner
  - Ensure all tests pass, ask the user if questions arise.

- [x] 8. InputGenerator
  - [x] 8.1 Implement the Input_Schema
    - `SchemaEntry` (with `fractionOnly()`), `InputSchema` (`hasRepeatable()`, `entryForLine`), and a `SchemaBuilder` walking leading statements, then paragraphs, with IF branches (then, else) and inline PERFORM bodies in place
    - `repeatable`: inside an inline PERFORM body at any IF depth, or inside a paragraph named by any out-of-line PERFORM; `divisorTarget`: the name occurs in any DIVIDE divisor or in the right subtree of a `/`, collected in one pass first, and also set for Fraction_Only_Targets
    - `InputGenerator.schema` and the constructors (loop budget 0 to 100, default 10, `IllegalArgumentException` otherwise)
    - `InputGeneratorTest` part 1: the schema of every sample (targets, PICs, lines, divisor, repeatable and fraction-only flags, as a table); an empty schema; loop budget 0, 100 and a rejected 101
    - _Requirements: 10.1, 10.2, 10.3, 10.4, 10.5, 10.6, 11.3_

  - [x] 8.2 Implement `LineValidity`
    - The Valid_Input_Line definition: for a Fraction_Only_Target only the empty line; for another numeric target the regex `[+-]?(\d+(\.\d*)?|\.\d+)`, length `≤ i + d`, digit counts and the sign rule (the empty line is invalid); for an alphanumeric target the length and the 0x20 to 0x7E range
    - `LineValidityTest`: the empty line is valid only for a Fraction_Only_Target; `.5` and `5` are invalid for `PIC V9`; sign, length and digit-count examples
    - _Requirements: 11.4, 11.7_

  - [x] 8.3 Implement `NumericDomain`
    - Only for `i ≥ 1` (constructor rejects a fraction-only PIC); canonical text (no `+`, no leading zeros, no trailing decimal zeros, no `-0`); strata by sign and minimal scale with `aMax(g, s)` and `BigInteger` counts; a uniform draw by stratum weight with a rejection sampler built on `Random.nextLong()`; the boundary set `B(entry)` in the design's fixed order without duplicates; zero removed from `B` and from the uniform draw for a Divisor_Target
    - `NumericDomainTest`: `9(3)V99` max 999.9 and min 0; `S9(3)V99` min −999; `S9` has no negatives; `9V99` smallest positive `.01`; `S9V99` negative closest to zero `-.1`; canonical text examples; a fraction-only PIC rejected
    - _Requirements: 12.1, 12.2, 12.4_

  - [x] 8.4 Implement `AlphanumericDomain` and `InputGenerator.generate`
    - `AlphanumericDomain`: with probability 1/2 one of the empty line, `n` printable characters, `n` spaces, or text followed by trailing spaces; otherwise a uniform length in `[0, n]` with characters 0x20 to 0x7E
    - `generate(schema, seed, runIndex)` and `generate(schema, seed, runs)`: `new Random(mix(seed + 0x9E3779B97F4A7C15L × (k + 1)))` with the SplitMix64 finalizer written out; only `nextInt(bound)`, `nextLong()` and `nextBoolean()`; one line per entry, plus `loopBudget` cycles when any entry is repeatable; the empty line for every Fraction_Only_Target with no random draw; boundary item when `nextBoolean()` is true, otherwise a uniform value
    - `InputGeneratorTest` part 2: `PIC V9`, `PIC SV9` and `PIC V9(3)` entries give only empty lines, also as Divisor_Targets; inserting a fraction-only entry does not change the next entry's lines; line counts with and without a repeatable entry
    - _Requirements: 11.1, 11.2, 11.4, 11.6, 11.7, 12.2, 12.3, 12.4, 12.5, 13.1_

  - [x] 8.5 Change the ACCEPT target choice in the program generators
    - `ProgramArbitraries` (test code only): `Item.fractionOnly()`, `FRACTION_ONLY_ACCEPT_ODDS = 400`, `acceptTarget()` as in the design, and `case 16` using it; `randomNumericPic()` unchanged
    - `GeneratorSanityTest.fractionOnlyAcceptTargetsAreRare`: seeds 0 to 4,999, at least 1,000 ACCEPTs, `fractionOnlyAccept × 100 ≤ acceptTargets` and `fractionOnlyOther × 100 ≥ otherNumeric`; the existing form-coverage test still passes
    - _Requirements: 1.1, 25.1, 25.2, 25.4_

- [x] 9. EquivalenceChecker and VerificationReport
  - [x] 9.1 Implement the report data models and `VerifyOptions`
    - `Verdict`, `ComparisonKind`, `RunComparison`, `FailureDetail`, `ShrunkFailure`, `Timings` (with `ZERO`), `VerificationReport` (lists copied with `List.copyOf`, `withoutTimings()`)
    - `VerifyOptions` (defaults 100 runs, no seed, 5 s; `withRuns`, `withSeed`, `withPerRunTimeout`; validation messages naming the ranges). It is created here because `EquivalenceChecker.check` takes it; task 11 exposes it through `Seance.verify`
    - `VerifyOptionsTest`: defaults; runs 0, 1, 200, 201; timeout 0, negative, 5 s, 5.001 s. `VerificationReportTest`: immutability of the lists and `withoutTimings()`
    - _Requirements: 17.1, 17.2, 17.4, 17.6, 19.2, 19.3, 19.4_

  - [x] 9.2 Implement `RunComparator`
    - `normalize` (every `\r\n` → `\n`, nothing else), `compare` following the comparison table, `firstDifferenceLine` with `split("\n", -1)` and a missing line counting as different
    - `RunComparatorTest`: each table row; `\r\n` against `\n` matches; a lone `\r` differs; `"A\nB\n"` against `"A\nB"` differs at line 3
    - _Requirements: 14.1, 14.2, 14.3, 14.4, 14.5, 14.6_

  - [x] 9.3 Implement `Verdicts` and `EquivalenceChecker.check`
    - `Verdicts.of` and the message texts of the design; the constructors (public, the fake-`Preparer` constructor for tests, and the package-private one with `shrinkBudget`, wired in task 12)
    - `check`: open the context and close it in `finally`; parse and validate the COBOL source and build the schema and all inputs; prepare COBOL on an I/O thread and Java on the calling thread, reading outcomes COBOL first, and map them with the preparation table; per input, run COBOL on the pool and Java on the calling thread, then compare; early stop when 3 inputs had a `TIMEOUT`; first 5 MISMATCH runs as Failure_Details; counters and timings; `HarnessUnavailableException` → `UNAVAILABLE` with the runs so far; `InterruptedException` → restore the flag and `INCONCLUSIVE` "verification was interrupted"; other `RuntimeException`s propagate after cleanup. Shrinking is added in task 12; until then `shrunk` is empty
    - `EquivalenceCheckerTest`: with fake sessions, every preparation row, every verdict message, early stop after 3 timeouts, `HarnessUnavailableException` mid-run; `@Tag("cobc")`: a hand-mutated sample through the separate-sources entry point gives `FAILED` with a Failure_Detail
    - Touches cobc: run the cobc tests locally as stated in the rules. Add the new classes to `structure.md`
    - _Requirements: 2.7, 2.8, 4.4, 4.5, 8.7, 8.10, 8.11, 15.1, 15.2, 15.3, 16.1, 16.2, 17.1, 17.2, 17.3, 17.4, 19.9, 23.12, 24.5_

- [x] 10. Checkpoint: input generation and checker
  - Ensure all tests pass, ask the user if questions arise.

- [x] 11. Verifier facade and concurrency limit
  - [x] 11.1 Implement `Verifier` and the `Seance.verify` overloads
    - `Verifier.verify` in the design's order: 51,200-byte UTF-8 limit → `ParseException("Source is larger than the 50 KB limit (… bytes)", 1, 1)`; `Seance.translate` with exceptions unchanged; seed from the options or `ThreadLocalRandom`; `CobcRunner.status()`; Runtime_Entry check; `PERMITS.tryAcquire()` or `BUSY` with the exact message; `EquivalenceChecker.check` in `try … finally release`
    - `Seance.verify(source)`, `verify(source, options)` (reads `SEANCE_RUNTIME_JAR` on every call, with the two "Runtime not found" messages) and `verify(source, options, runtimeEntry)`; one lazily created shared `CobcRunner`; the static 2-permit semaphore; the package-private test constructor with a semaphore, launcher and `afterClose` hook
    - SLF4J logging: one INFO line per verification, DEBUG per run, WARN for cleanup problems
    - `VerifierTest` (no cobc): 50 KB + 1 byte gives `ParseException` (1, 1) with no process started; a parse error propagates; a missing runtime entry; cobc missing gives "GnuCOBOL not available: …"; `cobc.cmd` first on PATH gives exactly the batch-wrapper message without the prefix; `BUSY` with both permits held and zero starts on a counting launcher; the permit released after an exception
    - Add `Verifier` to `structure.md`
    - _Requirements: 9.1, 9.2, 9.3, 13.3, 15.4, 15.5, 15.6, 19.1, 19.2, 19.5, 19.6, 19.7, 19.8, 20.1, 20.2, 20.3, 20.4, 24.2, 24.5_

  - [x] 11.2 Add the cobc examples for the facade
    - `VerifierTest` `@Tag("cobc")`: one sample gives `PASSED` and the `afterClose` hook sees no live pid and no remaining directory
    - `VerifierTest.fractionOnlyAcceptTargetsPass` (`@Tag("cobc")`): the design's `FRACTION-ONLY` program, default options and a fixed Seed, expects `PASSED`; it also checks that the schema marks F1 and F2 as fraction-only and F1 as a Divisor_Target, and that every Test_Input has the empty line at positions 2 and 3
    - Touches cobc: run the cobc tests locally as stated in the rules
    - _Requirements: 2.7, 2.8, 11.7, 12.5, 25.3, 23.12_

- [x] 12. Shrinker
  - [x] 12.1 Implement the Input_Measure and the candidates
    - `Shrinker.measure`: μ(numeric) = `2 × |v| × 10^d + (v < 0 ? 1 : 0)`, μ(fraction-only empty line) = 0, μ(alphanumeric) = length, summed as `BigInteger`
    - `Shrinker.candidates`: none for a Fraction_Only_Target; numeric candidates in the design's order (zero or, for a Divisor_Target, the smallest positive value; truncate to integer; drop the last decimal; halve; one unit closer to zero; absolute value); alphanumeric empty, first half, without the last character; each filtered by `LineValidity`, a smaller μ and the divisor rule
    - `ShrinkerTest` part 1: measure examples; candidates for `-12.75`, `0.5` and `'ABCD'`; no candidates for a fraction-only empty line; a Divisor_Target never gets zero
    - _Requirements: 18.1, 18.3_

  - [x] 12.2 Implement the greedy search and wire it into the checker
    - `Shrinker.shrink`: the greedy loop with the 5 s deadline, per-run timeout `min(T, deadline − now)`, a budget-cut run rejecting the candidate, `ShrinkResult` with `budgetExhausted`; a zero budget returns at once
    - `EquivalenceChecker`: after the runs, shrink the first MISMATCH with the open sessions under the same permit; build `ShrunkFailure` from the last accepted candidate or the original run; record `shrinkMillis`
    - `ShrinkerTest` part 2: the budget stop returns the best so far; a zero budget returns the input at once. `EquivalenceCheckerTest` `@Tag("cobc")`: the hand-mutated sample now also has a shrunk input that is valid and not larger by the measure
    - Touches cobc: run the cobc tests locally as stated in the rules
    - _Requirements: 17.5, 18.2, 18.4, 18.6, 23.12_

- [x] 13. Checkpoint: verify pipeline complete
  - Ensure all tests pass, ask the user if questions arise.

- [x] 14. Docker test runner
  - [x] 14.1 Add the test image and the scripts
    - `Dockerfile.test` `FROM seance-cobc-dev`, copying `/usr/share/maven` from `maven:3.9.9-eclipse-temurin-21`, installing `scripts/docker/test-build.sh` as `seance-test-build`, and creating `/home/probe/.m2` owned by `probe`
    - `scripts/docker/test-build.sh`: copy `/src` (without `.git`, `target`, `.jqwik-database`) to a scratch directory and `exec mvn -q clean verify "$@"`
    - `scripts/test-in-docker.sh [--cpus N] [--thorough] [-- <Maven args>]` and `scripts/test-in-docker.ps1 [-Cpus N] [-Thorough] [-MavenArgs …]`: validate `N`, exit 2 with usage on bad input; build `seance-cobc-dev` and `seance-test` when missing; `-Pthorough` first when the thorough flag is given; `docker run --rm [--cpus N] -v <repo>:/src:ro -v seance-m2:/home/probe/.m2 seance-test seance-test-build …` with every value a separate argument and no `sh -c` or `eval`; exit with Maven's status (`exit $LASTEXITCODE` in PowerShell, `ProcessStartInfo` with per-argument quoting as in `cobc-run.ps1`)
    - `.gitattributes`: `scripts/*.sh text eol=lf` (and the same for `scripts/docker/*.sh`)
    - `DockerRunnerFilesTest`: the files exist; `FROM seance-cobc-dev`; no `sh -c` and no `eval`; `--thorough` and `-Thorough` both pass `-Pthorough`; LF line endings in the shell scripts
    - _Requirements: 22.1, 22.2, 22.3, 22.4, 22.5, 22.6, 22.7, 22.8, 22.11_

  - [x] 14.2 Run the CR probes on Linux and document the runner
    - `ProbeCobcTest`: `assumeFalse(isWindows() && VERSION_DEPENDENT.contains(name))`, so `T9-accept-crlf` and `N19c-accept-truncation` run on Linux
    - `verification/README.md`: a "Running the full build on Linux" section with the default command, the thorough command (`--thorough` / `-Thorough`), the 1-CPU performance command, and the Windows-only skip of the CR probes
    - Add `Dockerfile.test`, `scripts/docker/` and `scripts/test-in-docker.*` to `structure.md`
    - _Requirements: 22.9, 22.10, 24.5_

- [x] 15. Checkpoint: full build in Docker
  - Run `scripts/test-in-docker` (Default_Tier, no CPU limit). This re-runs every `@Tag("cobc")` test of tasks 3.3, 9.3, 11.2 and 12.2 on Linux, plus the CR probes; fix any failure under the bug rules at the top
  - Ensure all tests pass, ask the user if questions arise.
  - _Requirements: 22.9, 24.3_

- [x] 16. Properties without cobc (100 tries each, `@Property(tries = 100)` in both tiers)
  - [x] 16.1 Write the frame round-trip property
    - **Property 14: Frames round-trip across both codecs**
    - `HarnessFramesProperties` in `seance-core` (runtime on the test classpath): Test_Inputs with empty lines, `\r`, NUL and frame-like bytes encoded with `HarnessFrames` and decoded with `HarnessProtocol`, then back to an equal Test_Input; every Outcome_Kind, flags, stdout of 0 to 65,536 bytes and diagnostic of 0 to 1,024 bytes encoded with `HarnessProtocol` and decoded with `HarnessFrames`; both directions within one codec too
    - On a counterexample, follow the counterexample rule
    - **Validates: Requirements 7.1, 7.2, 7.3, 7.4**

  - [x] 16.2 Write the malformed-frame property
    - **Property 15: Malformed frames are rejected**
    - `HarnessFramesProperties`: any cut inside a frame, any unknown type byte, any negative or over-limit length makes both decoders throw `ProtocolException`; a cut at a frame boundary is a clean end
    - On a counterexample, follow the counterexample rule
    - **Validates: Requirements 7.5**

  - [x] 16.3 Write the schema property
    - **Property 18: The schema matches the ACCEPT statements**
    - `InputGeneratorProperties`: for any generated program, one entry per `Accept` in the order of a test-side reference walk; declared PICs; `repeatable` and `divisorTarget` equal the reference rules; `fractionOnly()` exactly when the PIC has no integer digits
    - On a counterexample, follow the counterexample rule
    - **Validates: Requirements 10.1, 10.2, 10.3, 10.4, 10.5**

  - [x] 16.4 Write the numeric-domain property
    - **Property 19: The numeric domain matches brute force**
    - `NumericDomainProperties`: for `1 ≤ i`, `i + d ≤ 4` and both sign flags, compare with a brute-force enumeration over `0-9 . + -` filtered by `LineValidity` (stratum counts, `max`, `min`, smallest positive value, boundary items in the set and nonzero for a Divisor_Target); for `i ≥ 1` up to 18 digits, every drawn canonical text is a Valid_Input_Line
    - On a counterexample, follow the counterexample rule
    - **Validates: Requirements 12.1, 12.2, 11.4**

  - [x] 16.5 Write the line-validity property
    - **Property 6: Generated lines are valid**
    - `InputGeneratorProperties`: generated programs plus synthetic schemas (every `NumericPic` with `i + d ≤ 18`, every fraction-only PIC signed and unsigned and as a Divisor_Target, `PIC X(1..300)`), loop budget 0 to 100, any Seed: line count, `LineValidity` per line, empty lines for Fraction_Only_Targets, no `\r` or `\n`, no zero for a Divisor_Target that is not a Fraction_Only_Target
    - On a counterexample, follow the counterexample rule
    - **Validates: Requirements 11.1, 11.2, 11.4, 11.6, 11.7, 12.4, 12.5, 23.5**

  - [x] 16.6 Write the input-determinism property
    - **Property 4: Input generation is deterministic**
    - `InputGeneratorProperties`: two `generate` calls give equal lists; input `k` equals the single-input call; the SHA-256 of the inputs for three fixed (sample, seed) pairs equals a golden value committed in the test
    - On a counterexample, follow the counterexample rule
    - **Validates: Requirements 13.1, 13.2, 23.4**

  - [x] 16.7 Write the ACCEPT-fidelity property
    - **Property 7: ACCEPT stores exactly the written value**
    - `InputGeneratorProperties`: for any numeric entry and generated line, `CobolIO.acceptInto` (runtime at test scope) stores `new BigDecimal(line).setScale(d)` with no cutting; a Fraction_Only_Target's empty line stores zero
    - On a counterexample, follow the counterexample rule
    - **Validates: Requirements 11.5, 11.7**

  - [x] 16.8 Write the comparison property
    - **Property 16: Comparison follows the table**
    - `RunComparatorProperties`: all kind pairs with random outputs containing `\r\n`, lone `\r`, trailing spaces and case differences give the table result; `normalize` equals a byte-wise reference and is idempotent; for a MISMATCH with different outputs, lines before `firstDifferenceLine` are equal and the line at it differs or is missing
    - On a counterexample, follow the counterexample rule
    - **Validates: Requirements 14.1, 14.2, 14.3, 14.4, 14.5, 14.6**

  - [x] 16.9 Write the verdict and early-stop property
    - **Property 17: Verdicts and early stop follow the rules**
    - `EquivalenceCheckerProperties`: run counts 1 to 200 with scripts of fake outcome pairs; runs executed, no fake run after the third TIMEOUT input, the verdict from `Verdicts.of`, counters that add up, the first 5 mismatches in order, and the early-stop message exactly when it stopped early
    - On a counterexample, follow the counterexample rule
    - **Validates: Requirements 15.1, 15.2, 15.3, 16.1, 16.2, 17.1, 17.3**

  - [x] 16.10 Write the shrink-candidate property
    - **Property 13: Shrink candidates are valid and smaller**
    - `ShrinkerProperties`: every candidate is valid, has a smaller μ and is nonzero for a Divisor_Target that is not a Fraction_Only_Target; no candidates for a Fraction_Only_Target; `shrink` with a random monotone fake predicate returns an input that satisfies it, keeps fraction-only empty lines, and has a measure no larger than the start
    - On a counterexample, follow the counterexample rule
    - **Validates: Requirements 18.1, 18.3, 18.5**

- [x] 17. Properties on child processes
  - [x] 17.1 Write the harness-isolation property
    - **Property 8: Harness runs are isolated**
    - `BatchHarnessProperties` (`@Tag("slow")`, no cobc, `@Property(tries = 100)`): a pool of 20 generated and 6 sample programs compiled once in `@BeforeContainer`, one long-lived Batch_Child per pool program for `[T, T]`, and one fresh Batch_Child per try for `[T]`; all three outcomes equal
    - On a counterexample, follow the counterexample rule
    - **Validates: Requirements 6.3, 6.7, 23.6**

  - [x] 17.2 Write the timeout property
    - **Property 9: Endless loops time out**
    - `RunSessionProperties` (`@Tag("cobc")`, `@Tag("slow")`, `@TieredTries(3)`): looping programs from a small generator (never-true `PERFORM UNTIL`, random arithmetic, optional capped DISPLAY, random ACCEPTs before or after); with `T = 2 s` both sessions return `TIMEOUT` within `T + 2 s`, and no process of either session is alive afterwards
    - On a counterexample, follow the counterexample rule. Complete only when `scripts/test-in-docker` passes
    - **Validates: Requirements 2.3, 8.5, 23.7**

  - [x] 17.3 Write the output-cap property
    - **Property 10: Endless output is cut at the cap**
    - `RunSessionProperties` (`@Tag("cobc")`, `@TieredTries(10)`): endlessly printing programs (random DISPLAY operands, with or without NO ADVANCING, in an endless inline PERFORM); both sessions return `OUTPUT_LIMIT` with exactly 65,536 equal bytes
    - On a counterexample, follow the counterexample rule. Complete only when `scripts/test-in-docker` passes
    - **Validates: Requirements 2.4, 2.5, 6.6, 23.8**

- [x] 18. Checkpoint: pure and process-level properties
  - Ensure all tests pass, ask the user if questions arise.

- [x] 19. End-to-end cobc properties (complete only when `scripts/test-in-docker` passes)
  - [x] 19.1 Write the samples-equivalence property
    - **Property 1: Samples pass verification**
    - `VerifierProperties` (`@Tag("cobc")`, `@Tag("slow")`, `@TieredTries(3)`): any Sample_Program and any Seed gives `PASSED` with 100 runs executed and 100 matched
    - On a counterexample, follow the counterexample rule
    - **Validates: Requirements 23.1, 15.1, 14.3**

  - [x] 19.2 Write the differential property
    - **Property 2: Generated programs match GnuCOBOL**
    - `EquivalenceCheckerProperties` (`@Tag("cobc")`, `@Tag("slow")`, `@TieredTries(10)`): programs from `ProgramArbitraries.arbitraryProgram()` with at least one ACCEPT and one DISPLAY, printed with `CobolPrinter`, verified with 100 runs and a random Seed; the verdict is neither `FAILED` nor `UNAVAILABLE`; a `FAILED` report is printed with its Seed and shrunk input
    - On a counterexample, follow the counterexample rule. A difference caused by the translator or runtime is fixed only under the parser and translator change rules at the top
    - **Validates: Requirements 23.2, 14.1, 14.2, 1.2, 1.3, 1.4**

  - [x] 19.3 Write the mutation property
    - **Property 3: The checker detects mutants**
    - Test-side `JavaMutator`: single-site mutants for `.add(` ↔ `.subtract(` and `.multiply(` → `.add(`, the last digit of a `CobolMath.decimal("…")` literal, and the negation of `> 0`, `< 0`, `>= 0`, `<= 0`, `== 0`, `!= 0`, skipping comment lines and string literals
    - `EquivalenceCheckerProperties` (`@Tag("cobc")`, `@Tag("slow")`, `@Property(generation = GenerationMode.EXHAUSTIVE)` over the 18 (sample, operator) pairs, 18 tries in both tiers, fixed Seed per pair): the checker is built with a zero Shrink_Budget; the Default_Tier stops a pair at its first `FAILED` mutant and the Thorough_Tier (`Tier.current().isThorough()`) verifies every mutant; every `PASSED` mutant is listed in the output; a pair with no site is reported as "no mutants"
    - On a counterexample, follow the counterexample rule
    - **Validates: Requirements 23.3, 15.2, 17.3, 17.4, 26.2**

  - [x] 19.4 Write the shrunk-mutant property
    - **Property 12: Shrunk mutant inputs still fail**
    - `ShrinkerProperties` (`@Tag("cobc")`, `@Tag("slow")`, `@TieredTries(3)`): for (sample, operator, site, Seed) whose mutant gets `FAILED` (using `JavaMutator`), the shrunk input run through fresh sessions gives `MISMATCH`, every line is valid (the empty line for a Fraction_Only_Target) and nonzero for a Divisor_Target that is not a Fraction_Only_Target, and `measure(shrunk) ≤ measure(original)`
    - On a counterexample, follow the counterexample rule
    - **Validates: Requirements 18.1, 18.2, 18.3, 18.4, 18.5, 23.10**

  - [x] 19.5 Write the report-determinism property
    - **Property 5: Reports are deterministic**
    - `VerifierProperties` (`@Tag("cobc")`, `@Tag("slow")`, `@TieredTries(3)`): a sample or a `JavaMutator` mutant of one, any Seed, 20 runs; when every run ends `COMPLETED` or `CRASHED` on both sides, two verifications give equal `withoutTimings()` reports, comparing `shrunk` only when neither report has `budgetExhausted`
    - On a counterexample, follow the counterexample rule
    - **Validates: Requirements 13.4, 23.4**

  - [x] 19.6 Write the cleanup property
    - **Property 11: Verifications leave nothing behind**
    - `VerifierProperties` (`@Tag("cobc")`, `@Tag("slow")`, `@TieredTries(5)`): programs from the samples, the generators, the looping and the printing generators, any Seed, 10 runs and a 1 s Per_Run_Timeout; after `Verifier.verify` returns, every pid in `ctx.startedPids()` is dead and no path in `ctx.createdDirectories()` exists (through the `afterClose` hook)
    - On a counterexample, follow the counterexample rule
    - **Validates: Requirements 2.7, 2.8, 23.9, 23.11**

- [x] 20. Checkpoint: all correctness properties
  - Run `scripts/test-in-docker` (Default_Tier) and the Fast_Test_Command
  - Ensure all tests pass, ask the user if questions arise.

- [x] 21. Performance and default-tier budget
  - [x] 21.1 Add the performance test and measure it on one CPU
    - `VerifierPerformanceTest` (`@Tag("cobc")`, `@Tag("slow")`): every Sample_Program with 100 runs, `PASSED` asserted, each report's timings written to `target/verify-timings.md` and logged, each total under 30 s
    - Run it alone with `scripts/test-in-docker --cpus 1 -- -pl seance-core -am -Dtest=VerifierPerformanceTest -Dsurefire.failIfNoSpecifiedTests=false` (or the PowerShell equivalent) and record the timings per sample in `KIRO_NOTES.md`
    - If any sample takes 30 s or more, optimize in the design's order (warm javac at Verifier construction, AppCDS archive for `BatchHarness`, two COBOL processes at a time on several CPUs; reusing one COBOL working directory needs a requirement change, so raise it with the user first) and measure again before starting task 21.2
    - _Requirements: 21.1, 21.2, 21.3, 21.4_

  - [x] 21.2 Check the Default_Tier budget
    - Run `scripts/test-in-docker` with no CPU limit and measure the wall-clock time of `mvn -q clean verify`; record it in `KIRO_NOTES.md`
    - If it exceeds 5 minutes, lower the counts in the design's order (Property 12 to 2, Property 11 to 3, Properties 5 and 9 to 2, Property 1 to 2), keep Properties 2 and 3 at 10 or more, and write the chosen counts into the design's try-count table
    - _Requirements: 26.2, 26.3, 26.4, 26.5_

- [x] 22. Checkpoint: performance and budget
  - Ensure all tests pass, ask the user if questions arise.

- [x] 23. Run the thorough tier once
  - Run `scripts/test-in-docker.sh --thorough` (or `scripts\test-in-docker.ps1 -Thorough`)
  - Record in `KIRO_NOTES.md` the wall-clock duration, the try count of each property (100 each, Property 3 with 18 exhaustive pairs verifying every mutant), and the results, including every counterexample found
  - Handle every counterexample with the counterexample rule and the parser and translator change rules, then run the Default_Tier again
  - _Requirements: 24.4, 24.8, 26.6_

- [x] 24. Final notes and housekeeping
  - `KIRO_NOTES.md` "Spec-driven development": how the `equivalence-checker` spec was structured (process safety first, CobcRunner, batch harness, JavaRunner, input generation, checker, facade, shrinking, Docker runner, 19 properties, two test tiers), the Batch_Harness design (one child JVM, fresh class loader per run, length-framed protocol), and what differential testing found
  - `MEMORY.md`: status of the spec, decisions beyond the spec, environment notes (the `seance-test` image, the `seance-m2` volume, the commands); `CHANGELOG.md`: the user-visible changes and every bug fix
  - Confirm that `structure.md` lists every new class, script and folder
  - Finish with the Fast_Test_Command and `scripts/test-in-docker` passing
  - _Requirements: 24.1, 24.5, 24.7_

## Notes

- No task is optional; every test task is required (user rule and `tech.md`).
- Each task references specific requirement clauses for traceability; property tasks name their design property number and the try counts of "Test tiers".
- Cobc-dependent work before task 14 runs locally with the MSYS2 `cobc.exe`; checkpoint 15 re-runs all of it on Linux in Docker, and from then on cobc tasks finish with `scripts/test-in-docker`.
- The dependency graph is sequential because every task ends with a Maven build in the same working tree, and several property tasks write the same `*Properties` class.

## Task Dependency Graph

```json
{
  "waves": [
    { "id": 0, "tasks": ["1.1"] },
    { "id": 1, "tasks": ["1.2"] },
    { "id": 2, "tasks": ["1.3"] },
    { "id": 3, "tasks": ["2.1"] },
    { "id": 4, "tasks": ["2.2"] },
    { "id": 5, "tasks": ["2.3"] },
    { "id": 6, "tasks": ["3.1"] },
    { "id": 7, "tasks": ["3.2"] },
    { "id": 8, "tasks": ["3.3"] },
    { "id": 9, "tasks": ["4"] },
    { "id": 10, "tasks": ["5.1"] },
    { "id": 11, "tasks": ["5.2"] },
    { "id": 12, "tasks": ["5.3"] },
    { "id": 13, "tasks": ["6.1"] },
    { "id": 14, "tasks": ["6.2"] },
    { "id": 15, "tasks": ["6.3"] },
    { "id": 16, "tasks": ["7"] },
    { "id": 17, "tasks": ["8.1"] },
    { "id": 18, "tasks": ["8.2"] },
    { "id": 19, "tasks": ["8.3"] },
    { "id": 20, "tasks": ["8.4"] },
    { "id": 21, "tasks": ["8.5"] },
    { "id": 22, "tasks": ["9.1"] },
    { "id": 23, "tasks": ["9.2"] },
    { "id": 24, "tasks": ["9.3"] },
    { "id": 25, "tasks": ["10"] },
    { "id": 26, "tasks": ["11.1"] },
    { "id": 27, "tasks": ["11.2"] },
    { "id": 28, "tasks": ["12.1"] },
    { "id": 29, "tasks": ["12.2"] },
    { "id": 30, "tasks": ["13"] },
    { "id": 31, "tasks": ["14.1"] },
    { "id": 32, "tasks": ["14.2"] },
    { "id": 33, "tasks": ["15"] },
    { "id": 34, "tasks": ["16.1"] },
    { "id": 35, "tasks": ["16.2"] },
    { "id": 36, "tasks": ["16.3"] },
    { "id": 37, "tasks": ["16.4"] },
    { "id": 38, "tasks": ["16.5"] },
    { "id": 39, "tasks": ["16.6"] },
    { "id": 40, "tasks": ["16.7"] },
    { "id": 41, "tasks": ["16.8"] },
    { "id": 42, "tasks": ["16.9"] },
    { "id": 43, "tasks": ["16.10"] },
    { "id": 44, "tasks": ["17.1"] },
    { "id": 45, "tasks": ["17.2"] },
    { "id": 46, "tasks": ["17.3"] },
    { "id": 47, "tasks": ["18"] },
    { "id": 48, "tasks": ["19.1"] },
    { "id": 49, "tasks": ["19.2"] },
    { "id": 50, "tasks": ["19.3"] },
    { "id": 51, "tasks": ["19.4"] },
    { "id": 52, "tasks": ["19.5"] },
    { "id": 53, "tasks": ["19.6"] },
    { "id": 54, "tasks": ["20"] },
    { "id": 55, "tasks": ["21.1"] },
    { "id": 56, "tasks": ["21.2"] },
    { "id": 57, "tasks": ["22"] },
    { "id": 58, "tasks": ["23"] },
    { "id": 59, "tasks": ["24"] }
  ]
}
```
