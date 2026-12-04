# GnuCOBOL probes

Small COBOL programs that show what GnuCOBOL really does. Their recorded output is the ground truth
for `seance-runtime` and the translator (`.kiro/steering/cobol-semantics.md`, "Verified against
GnuCOBOL").

- **GnuCOBOL version:** 3.2.0 (Docker dev image `seance-cobc-dev`, built from `Dockerfile.dev`:
  `eclipse-temurin:21-jdk` + apt `gnucobol3`). Recorded 2026-12-04.
- Each probe prints every value between `[` `]` so trailing spaces are visible.
- `<probe>.in` is the stdin file (absent means empty stdin). `<probe>.expected` is the exact stdout
  from the Docker image, or the single line `COMPILE ERROR` when `cobc` rejected the program.

## Commands

```
scripts/run-probes.sh             # compare every probe with its .expected file (needs Docker)
scripts/run-probes.sh --record    # rewrite the .expected files
scripts\run-probes.ps1            # same on Windows
scripts\run-probes.ps1 -Record
scripts/cobc-run.sh verification/T1-display-unsigned.cbl   # run one probe
```

`ProbeCobcTest` (`@Tag("cobc")`) runs the probes with a local `cobc` instead of Docker.

## Version-dependent probes

The local MSYS2 build of GnuCOBOL 3.2.0 on Windows differs from the Linux build in one place: it strips
the `\r` of a CRLF line in `ACCEPT`. `ProbeCobcTest` skips these probes with a message: `T9-accept-crlf`,
`N19c-accept-truncation`. The Docker (Linux) result is the one the runtime follows.

## Running the full build on Linux

Every `@Tag("cobc")` test (the probes included) runs on Linux, with the same GnuCOBOL package as the dev image,
through the test image `seance-test` (`Dockerfile.test`: the dev image plus Maven). The CR probes
`T9-accept-crlf` and `N19c-accept-truncation` run there too.

```sh
scripts/test-in-docker.sh                       # Default_Tier: mvn -q clean verify in the container
scripts/test-in-docker.sh --thorough            # Thorough_Tier: every property runs 100 tries (-Pthorough)
scripts/test-in-docker.sh --cpus 1              # same with one CPU, for the performance check
scripts/test-in-docker.sh -- -pl seance-core -am -Dtest=VerifierTest   # extra Maven arguments after --
```

```powershell
scripts\test-in-docker.ps1                      # Default_Tier
scripts\test-in-docker.ps1 -Thorough            # Thorough_Tier
scripts\test-in-docker.ps1 -Cpus 1              # one CPU
scripts\test-in-docker.ps1 -MavenArgs '-pl','seance-core','-am','-Dtest=VerifierTest'
```

The repository is mounted read-only at `/src` and copied to a scratch directory inside the container, so nothing
is written to your checkout. The Maven repository lives in the Docker volume `seance-m2`, so only the first run
downloads dependencies. To pick up a changed `Dockerfile.test`, run `docker rmi seance-test`. Exit status 2
means bad arguments or a failed image build; otherwise the exit status is Maven's.
## Probes

| Probe | Behaviour | Table row |
|---|---|---|
| `T1-display-unsigned` | DISPLAY of unsigned numeric items, decimal point shown | T1 |
| `T2-display-signed` | DISPLAY of signed items, `+` for zero | T2 |
| `T3-overflow` | high-order truncation for ADD, SUBTRACT, MULTIPLY, DIVIDE, COMPUTE | T3 |
| `T4-intermediate` | division precision inside COMPUTE, with and without ROUNDED | T4 |
| `T5-divide-by-zero` | zero divisor leaves the field unchanged | T5 |
| `T6-accept-invalid` (+ `.in`) | ACCEPT of invalid text, empty line, EOF | T6 |
| `T7-display-literal` | DISPLAY of numeric literals, ZERO, SPACES | T7 |
| `T8-rounded-negative` | ROUNDED and truncation at 2.5 and -2.5 | T8 |
| `T9-accept-crlf` (+ `.in`, CRLF) | CR handling and cutting of ACCEPT lines | T9 |
| `N1-move-numeric` | MOVE truncation, negative into unsigned, negative zero | N1 |
| `N2-move-alnum` | MOVE between alphanumeric items and literals | N2 |
| `N3-move-to-alnum` | MOVE of numeric items, literals, ZERO, SPACES into alphanumeric | N3 |
| `N4-rounded-half` | ROUNDED at .5, carry into a dropped digit, ROUNDED on one of two targets | N4 |
| `N5-unsigned-negative` | negative result into an unsigned field, every verb | N5 |
| `N6-roles-add` | operand roles of ADD, receiver that is also an addend | N6 |
| `N6b-add-sequential` | addends are summed before they are added | N6b |
| `N7-roles-subtract` | operand roles of SUBTRACT | N7 |
| `N8-roles-multiply` | operand roles of MULTIPLY | N8 |
| `N9-roles-divide` | operand roles of DIVIDE, ROUNDED | N9 |
| `N10-display-multi` | DISPLAY of several operands, NO ADVANCING | N10 |
| `N11-alnum-compare` | alphanumeric comparison with padding, ZERO, SPACES | N11 |
| `N11b-zero-spaces` | `ZERO = SPACES` | N11b |
| `N12-perform-times` | TIMES count read once; negative and zero counts | N12 |
| `N12b-times-decimal-item`, `N12c-times-decimal-literal` | decimal TIMES counts are compile errors | N12b, N12c |
| `N13-varying` | VARYING step truncation, FROM truncation, BY read each step | N13 |
| `N14-value-alnum-long` ... `N17-value-negative-unsigned` | VALUE clauses that do not fit | N14–N17 |
| `N18-power`, `N18b-power-zero`, `N18c-unary-minus-power`, `N18d-power-large`, `N18e-power-items` | exponentiation, unary minus, 64-bit folding of literal powers | N18–N18e |
| `N19-accept-numeric` (+ `.in`), `N19b-accept-numeric-wide` (+ `.in`), `N19c-accept-truncation` (+ `.in`) | ACCEPT numeric text grammar and cutting | N19–N19c |
| `N20-divide-in-condition`, `N20b-divide-in-until`, `N20c-divide-zero-more`, `N20d-divide-zero-arith` | division by zero inside conditions | N20 |
| `N21-sign-conditions` | POSITIVE / NEGATIVE / ZERO and NOT forms | N21 |
| `N26-empty-literal` | Zero-length literal in DISPLAY, MOVE and a comparison | N26 |
| `N22-control-flow` | fall-through, PERFORM return, GOBACK | N22 |
