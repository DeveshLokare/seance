---
inclusion: always
---

# Tech stack and conventions

## Stack
- **Java 21**: use records, sealed interfaces, pattern-matching `switch`, and text blocks.
- **Maven multi-module** build (modules in `structure.md`). Spring Boot 3.x is used in `seance-web` only.
- **Parser**: hand-written lexer plus recursive-descent parser. Do not use ANTLR or any third-party COBOL parser.
- **Numerics**: `java.math.BigDecimal` only. Never use `double` or `float` for COBOL data or arithmetic.
- **Tests**: JUnit 5, AssertJ, jqwik (property-based testing).
- **Reference compiler**: GnuCOBOL 3.x (`cobc -x`), default dialect, fixed source format.
- **Frontend**: static HTML, CSS, and vanilla JS in `seance-web/src/main/resources/static`. No npm, no build step, no frontend framework.
- **LLM**: accessed only through the `ExplanationService` interface. The implementation calls an LLM HTTP API using `java.net.http.HttpClient`. The API key comes from env var `SEANCE_LLM_API_KEY` and the model from `SEANCE_LLM_MODEL`. If the key is missing, wire in `NoOpExplanationService`, which returns "Explanation unavailable". The bundled samples' stored explanations (`samples/<name>.explain.json`) and the in-memory cache are always checked first, so `NoOpExplanationService` only replaces the model call. Only free models (IDs ending with `:free`) are allowed; fallbacks come from `SEANCE_LLM_FALLBACK_MODELS`.

## Dependencies
Allowed without asking: Spring Boot starters (web, validation, test), JUnit 5, AssertJ, jqwik, Jackson, SLF4J. Anything else: ask first.
`seance-runtime` has **zero** dependencies. `seance-core` must not depend on Spring.

## Commands
- Full build and all tests: `mvn -q clean verify`
- Fast tests (no `cobc` needed): `mvn test -DexcludedGroups=cobc`
- Run locally: `mvn -q install -DskipTests` then `mvn -pl seance-web spring-boot:run`
- Build or test `seance-web` on its own with `mvn -pl seance-web -am …` (for example `mvn -pl seance-web -am test`), or after a prior `mvn install`: `seance-web` depends on the `seance-core` test-jar, which `-pl seance-web` alone does not build.
- Docker: `docker build -t seance .` then `docker run -p 8080:8080 -e SEANCE_LLM_API_KEY=... seance`

## Executing untrusted code (important)
User-submitted COBOL and the Java generated from it are untrusted and may loop forever.
- Compile generated Java in-process with `javax.tools.JavaCompiler` into a fresh temp directory.
- **Run** generated Java and compiled COBOL binaries **only in a child process** (`ProcessBuilder`), never inside the server JVM.
- Every child process: 5 s wall-clock timeout (then `destroyForcibly()`), stdout and stderr capped at 64 KB, Java children started with `-Xmx64m`, working directory is a fresh temp dir that is deleted afterwards.
  - The 5 s timeout applies to each run. A batch child JVM (one JVM running many inputs in sequence) gets 5 s per run, and its lifetime is bounded by its runs plus one 5 s start-up allowance.
  - Compiles have their own limit, the compile timeout: `SEANCE_COMPILE_TIMEOUT` seconds (default 30, 1 to 600) for the `cobc` child process and for the in-process Java compile, so a slow compile never counts against the per-run limit. The server always uses 5 s per run. Only the property tests that run real programs set a longer per-run timeout (20 s, `VerifySupport.PROPERTY_RUN_TIMEOUT`), so a busy CI machine does not turn slow runs into timeouts.
- Pass arguments to `ProcessBuilder` as a list. Never build shell command strings from user input.
- Reject source larger than 50 KB. Limit concurrent verifications with a semaphore (2 permits).

## Container image
- The runtime image needs a **JDK, not a JRE**: `ToolProvider.getSystemJavaCompiler()` returns `null` on a JRE.
- Base image: `eclipse-temurin:21-jdk`. Install GnuCOBOL with apt: package `gnucobol3` (the `gnucobol` metapackage installs the same release; on this base image it is GnuCOBOL 3.2.0). Never install `gnucobol4`, which is a 4.0 early snapshot. `Dockerfile.dev` builds the same image for running probes.
- Copy the `seance-runtime` jar to `/opt/seance/seance-runtime.jar` and pass its path via `SEANCE_RUNTIME_JAR`.
- The server listens on `${PORT:8080}`.
- The JVM runs under `tini` (PID 1), so orphaned grandchildren of killed runs are reaped; `scripts/test-in-docker` uses `docker run --init` for the same reason.

## Code conventions
- No Lombok. AST nodes and DTOs are immutable records.
- Errors extend `SeanceException(String message, int line, int column)`: `ParseException`, `UnsupportedFeatureException`, `TranslationException`. The API returns them as JSON `{ "error", "line", "column" }` with HTTP 422.
- No `System.out` in application code (generated code and `CobolIO` excepted); use SLF4J.
- Keep classes small and focused; prefer pure functions in `seance-core`.

## Testing rules
- Every runtime class (`CobolNumeric`, `CobolAlphanumeric`, `CobolIO`) has unit tests **and** jqwik properties.
- Tests that need `cobc` are annotated `@Tag("cobc")` and skip themselves (JUnit assumption) when `cobc` is not on `PATH`.
- Two test tiers:
  - **Default tier** (no flag): the full `@Tag("cobc")` suite must finish in about 5 minutes when run with `scripts/test-in-docker` (no CPU limit). Expensive properties run reduced tries (10–20 for the per-program differential and mutation properties; other `cobc` properties as many tries, up to 100, as fit the budget). Properties that need no `cobc` keep 100 tries.
  - **Thorough tier**: every property runs 100 tries. Select it with `mvn -q clean verify -Pthorough`, the system property `-Dseance.thorough=true`, or `scripts/test-in-docker.sh --thorough` / `scripts/test-in-docker.ps1 -Thorough`.
- **When a jqwik property finds a counterexample, first add it as a plain `@Example` regression test, then fix the code.** Also add a one-line entry to `KIRO_NOTES.md` describing the bug.
- A spec task is only complete when `mvn -q clean verify` passes in the default tier (or the fast test command, if `cobc` is unavailable locally). Run the thorough tier at the end of a spec and record its duration and results in `KIRO_NOTES.md`.
