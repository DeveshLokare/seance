# Séance

[![CI](https://github.com/DeveshLokare/seance/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/DeveshLokare/seance/actions/workflows/ci.yml)

> Talk to your dead code.

Séance resurrects legacy COBOL. It translates a COBOL program into readable Java 21, explains it in plain
English, and **proves** the translation behaves the same: it runs the original with GnuCOBOL and the
generated Java on the same generated inputs and compares their output, run by run.

The translation is deterministic code, never LLM output. A language model is used only for the
explanation panel and name suggestions, which the UI labels as AI-generated.

![Screenshot of Séance: COBOL on the left, Java on the right, verification below](<img width="1920" height="1080" alt="Screenshot (322)" src="https://github.com/user-attachments/assets/ca2c59bb-2e95-46a7-a8d9-24704cfd4120" />
)
<!-- Screenshot placeholder: add docs/screenshot.png -->

**Live demo:** <https://200.97.177.16.sslip.io/>

## Quick start

You need Docker. From a fresh clone:

```sh
docker build -t seance .
docker run -p 8080:8080 seance
```

Open <http://localhost:8080>, pick a sample (or **Open .cbl file**, or drop a file onto the editor), press
**Summon**, then **Verify**. **Download .java** saves the translation; it runs with the runtime jar from
**Download runtime jar** (`javac -cp seance-runtime.jar Payroll.java`, then
`java -cp seance-runtime.jar:. Payroll`, or `java -cp "seance-runtime.jar;." Payroll` on Windows).

To explain programs other than the bundled samples, pass an OpenRouter key:
`docker run -p 8080:8080 -e SEANCE_LLM_API_KEY=... seance`. For a public server, use the hardened
Compose deployment in [`docs/DEPLOY.md`](docs/DEPLOY.md).

## Local development

Requirements: JDK 21, Maven 3.9+, and GnuCOBOL 3.x (`cobc` on `PATH`) for the `cobc`-tagged tests.

- Full build and all tests: `mvn -q clean verify`
- Fast tests (no GnuCOBOL needed): `mvn test -DexcludedGroups=cobc`
- Run locally: `mvn -q install -DskipTests`, then `mvn -pl seance-web spring-boot:run`
- Building or testing `seance-web` on its own needs the reactor: `mvn -pl seance-web -am test` (or any other goal with `-pl seance-web -am`), or a prior `mvn install`. `seance-web` uses the `seance-core` test-jar, which `mvn -pl seance-web` without `-am` does not build.
- Linux build with GnuCOBOL in Docker: `scripts/test-in-docker.sh` (or `scripts\test-in-docker.ps1`).

## Architecture

```mermaid
flowchart LR
    subgraph Translate
        A[COBOL text] --> B[SourceNormalizer] --> C[Lexer] --> D[Parser] --> E[AST] --> F[Validator] --> G[JavaEmitter] --> H[Java source]
    end
    subgraph Verify
        H --> I["JavaCompiler (in-process)"] --> J["JavaRunner (child JVM)"]
        A --> K["CobcRunner (cobc -x, binary as child)"]
        J --> L[EquivalenceChecker]
        K --> L
        L --> M[VerificationReport]
    end
    N[InputGenerator] --> J
    N --> K
```

Modules: `seance-runtime` (the tiny library generated Java uses), `seance-core` (front end, translator,
verifier; no Spring), `seance-web` (Spring Boot API and the static UI). The HTTP API:

| Endpoint | Purpose |
|---|---|
| `POST /api/translate` `{ source }` | `{ java, className, warnings[], names{} }`: the Java, its public class name (the UI saves it as `<className>.java`), warnings, COBOL-to-Java names |
| `POST /api/verify` `{ source, runs?, seed? }` | verdict, run counts, seed, failures, minimal counterexample |
| `POST /api/explain` `{ source }` | summary, paragraph explanations, name suggestions (AI-generated) |
| `POST /api/haunt` `{ source, runs?, seed? }` | "Haunt the Java": verifies one deliberately broken line of the server's own translation, to show the checker catches it (never accepts Java) |
| `GET /api/samples`, `GET /api/samples/{id}` | the bundled sample programs |
| `GET /api/health` | app status and GnuCOBOL availability |
| `GET /download/seance-runtime.jar` | the runtime jar that downloaded Java needs, from `SEANCE_RUNTIME_JAR` (attachment, `application/java-archive`, cacheable for an hour; not rate limited); 404 with an error body when the file is missing |

`POST /api/verify` (and `/api/haunt`) also return `runRecords`: one entry per executed run, in run
order (it has `runs` entries; a verification that stopped early or never ran has fewer or none).

| Field | Type | Meaning |
|---|---|---|
| `index` | number | 1-based run number |
| `inputLines` | string[] | the stdin lines of the run, as generated for the seed |
| `outcome` | string | `MATCHED`, `MISMATCHED`, `TIMEOUT`, `CRASHED` or `INCONCLUSIVE` |
| `comparison` | string | `MATCH`, `MISMATCH` or `INCONCLUSIVE`; `runsMatched`, `runsMismatched` and `runsInconclusive` count these (a `TIMEOUT` is a `MISMATCH` when only one side timed out) |
| `detailsOmitted` | boolean | `true` once the run list reached about 1 MB; such entries have only the five fields above |
| `cobolKind`, `javaKind` | string | how each side ended: `COMPLETED`, `TIMEOUT`, `CRASHED` or `OUTPUT_LIMIT` |
| `cobolOutput` | string | GnuCOBOL's output (`\r\n` normalized to `\n`), cut to 100 lines and 4 KB |
| `javaOutput` | string | the Java output, cut the same way; absent for `MATCHED` runs, where it equals `cobolOutput` |
| `truncated` | boolean | whether either output was cut |
| `firstDifferenceLine` | number | 1-based first differing line of the full outputs; absent when they are equal |
| `cobolMillis`, `javaMillis` | number | wall-clock time of each run |

Deployment:

```mermaid
flowchart LR
    B[Browser] -->|"HTTPS :443"| CADDY
    subgraph VPS["VPS (ufw: 22, 80, 443)"]
        CADDY["caddy:2: automatic HTTPS, gzip/zstd, 64 KB body limit on /api/*"]
        SEANCE["seance: no published port, 2 CPUs, 3 GB, 256 PIDs, read-only, no capabilities, exec tmpfs /tmp"]
        CADDY -->|"reverse_proxy seance:8080"| SEANCE
    end
    SEANCE -. "HTTPS, only when a key is set" .-> OR[openrouter.ai]
```

## Supported COBOL subset

GnuCOBOL 3.x (`cobc -x`, default dialect, fixed format) is the reference. Supported (v1):

- Divisions: IDENTIFICATION (`PROGRAM-ID`), ENVIRONMENT (configuration ignored), DATA with
  WORKING-STORAGE only, PROCEDURE with paragraphs (statements before the first paragraph allowed).
- Data: levels 01, 05–49, 77; `PIC 9`, `S`, `V`, `X` with repetition, up to 18 digits; USAGE DISPLAY;
  `VALUE` literals, `ZERO`, `SPACES`. Group items are containers only.
- Statements: `MOVE`, `ADD`, `SUBTRACT`, `MULTIPLY`, `DIVIDE` (with `GIVING`, `ROUNDED`), `COMPUTE`
  (`+ - * / **`), `IF/ELSE/END-IF`, `PERFORM` (paragraph, `TIMES`, `UNTIL`, `VARYING`, inline forms),
  `DISPLAY` (with `NO ADVANCING`), `ACCEPT`, `STOP RUN`, `GOBACK`, `CONTINUE`.
- Conditions: relational operators and their word forms, `AND`, `OR`, `NOT`, parentheses, sign
  conditions.

Not supported (each gives a clear error naming the construct and its line): file I/O, `EVALUATE`,
`GO TO`, `CALL`, `STRING`/`UNSTRING`/`INSPECT`, 88-levels, `OCCURS`, `REDEFINES`, edited PICs,
`COMP`/`COMP-3`, `COPY`, SECTIONs, `ON SIZE ERROR`, `PERFORM ... THRU`, and a division inside a
condition unless the divisor is a non-zero literal. The full rules, with every behaviour checked against
GnuCOBOL, are in [`.kiro/steering/cobol-semantics.md`](.kiro/steering/cobol-semantics.md).

## Testing

- **Default tier** (no flag): property tests run reduced tries where they need GnuCOBOL or a running
  app; the full `cobc` suite takes about 5 minutes in `scripts/test-in-docker`.
- **Thorough tier**: every property runs 100 tries. `mvn -q clean verify -Pthorough`, or
  `scripts/test-in-docker.sh --thorough` / `scripts\test-in-docker.ps1 -Thorough`.
- Tests that need `cobc` are tagged `cobc` and skip themselves when it is not on `PATH`.
- No test contacts an external host; OpenRouter is replaced by a local fake server.
- **Generated inputs aim at branch decisions.** Numeric ACCEPT targets often get the numbers that
  conditions compare with (and their neighbours). An alphanumeric ACCEPT target that a condition compares
  with literals (`PERFORM ... UNTIL WS-AGAIN = 'N' OR WS-AGAIN = 'n'`) gets one of those literals, cut to
  the field length, in half of its lines, and input `k` gives it literal `k` first, so every literal is
  tried once the run count reaches the number of literals. Without this a menu loop like the fixture
  `seance-core/src/test/resources/fixtures/simple-interest-menu.cbl` ran out of input and timed out.
  The rules are in `.kiro/steering/cobol-semantics.md` ("Input generation notes").

## Configuration

The app reads these environment variables (all optional for `docker run`; `deploy/.env.example`
documents them for the Compose deployment):

| Variable | Default | Purpose |
|---|---|---|
| `SITE_ADDRESS` | (required for Compose) | domain name or `<server-ip>.sslip.io`, used by Caddy only |
| `SEANCE_LLM_API_KEY` | empty | OpenRouter key; without it only the bundled samples are explained (stored explanations) |
| `SEANCE_LLM_MODEL` | `nvidia/nemotron-3-ultra-550b-a55b:free` | primary model; must end with `:free` |
| `SEANCE_LLM_FALLBACK_MODELS` | `google/gemma-4-31b-it:free` | comma-separated fallbacks, each `:free`; empty for none |
| `SEANCE_LLM_DAILY_CAP` | `40` | model requests per UTC day, 0 to 1000 |
| `SEANCE_RATE_LIMIT_PER_MINUTE` | `10` | requests per minute per client to each of verify and explain |
| `SEANCE_COMPILE_TIMEOUT` | `30` | seconds each compile (cobc and the generated Java) may take, 1 to 600; separate from the 5 s limit per run |
| `SEANCE_WORK_DIR` | `/tmp/seance` | verification temporary files; read only by the image entrypoint, which passes it as `-Djava.io.tmpdir` (outside the container the JVM's temp directory is used) |

A bad value (for example a model ID without `:free`) stops start-up with a message naming the variable.

## Security model

Séance runs code that visitors submit, so every layer assumes the input is hostile.

- **Validation before GnuCOBOL.** Every program is parsed and validated against the supported subset
  before `cobc` is started. `CALL "SYSTEM"` and every other unsupported statement is rejected with HTTP
  422 and never reaches the compiler; API tests with a fake `cobc` that logs its calls lock this in.
- **Child-process limits.** Generated Java and compiled COBOL run only in child processes, never in the
  server JVM: 5 s per run, stdout and stderr capped at 64 KB, Java children with `-Xmx64m`, a fresh
  temporary directory per verification that is deleted afterwards, and at most 2 verifications at once
  (a third gets HTTP 429).
- **Input limits.** Source over 50 KB is rejected (HTTP 413) before any work; request bodies over
  128 KB are cut off while read (Caddy also rejects `/api/*` bodies over 64 KB).
- **Rate limits.** 10 requests per minute per client for each of `/api/verify` and `/api/explain`;
  the client address comes from `X-Forwarded-For` only when the direct peer is the private proxy.
- **Container hardening.** Non-root user, read-only root file system, all capabilities dropped,
  `no-new-privileges`, 2 CPUs, 3 GB memory, 256 PIDs, an exec-enabled 512 MB tmpfs for build output, and
  no published port except through Caddy.
- **Model output is untrusted text.** It is parsed into a bounded structure (length limits, only names
  that exist in the program), never executed or fed to the translator, and shown with `textContent`.
  The page sends a strict Content-Security-Policy (`default-src 'none'`, same-origin scripts and styles
  only), `nosniff`, and `no-referrer`. Only free models are ever requested, under a daily cap.
- **Errors leak nothing.** Error responses are `{ error, line, column }` with no stack traces or
  paths; submitted programs are logged only as a hash and a length.

## Project notes

How Kiro was used to build Séance (specs, steering, property-based testing, bugs found) is in
[`KIRO_NOTES.md`](KIRO_NOTES.md).

## License

Séance is released under the MIT License; see [`LICENSE`](LICENSE).
