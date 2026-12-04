# Design Document

## Overview

The translator turns a validated COBOL `Program` AST into one Java 21 source file that behaves like the GnuCOBOL binary of the same program. It has three layers, built in this order:

```
                 GnuCOBOL ground truth (Dockerfile.dev, scripts/, verification/)
                         │ fixes the rules in cobol-semantics.md
                         ▼
seance-runtime   CobolNumeric · CobolAlphanumeric · CobolIO · CobolMath · StopRun · SizeError
                         ▲ called by generated code
                         │
seance-core      Seance.translate(source)
                   FrontEnd ─► Validator ─► NameMapper ─► JavaEmitter ─► TranslationResult
                 JavaCompilation.compile(className, javaSource) ─► CompilationResult
```

The design follows three rules.

- **The runtime holds the semantics; the generated code shows the structure.** Every store, display, compare, and division rule lives in `seance-runtime`, where unit tests and properties cover it once. Generated code is plain Java control flow (`if`, `while`, `for`, method calls) that a reader can follow line by line against the COBOL.
- **GnuCOBOL decides.** Every rule below that comes from `cobol-semantics.md` cites the Verified_Table row it depends on. Rules marked **(probe)** are expected behaviour that the first task confirms or corrects. The runtime is written after that task, from the updated table.
- **No guessing.** The translator handles every AST node exhaustively with pattern-matching `switch` over the sealed interfaces, so a new node type is a compile error, not a silent skip.

### What this spec reuses from `cobol-parser`

| Reused | Use here |
|---|---|
| `FrontEnd.parse`, `Validator.validate` | First two stages of `Seance.translate`; their exceptions pass through unchanged. |
| AST records in `dev.seance.core.ast` | Input to `NameMapper` and `JavaEmitter`. `Statement.line()` and `statementText()` drive the `// L<n>:` comments. |
| `SymbolTable` | Name lookup for PIC and kind of every referenced item. |
| `ProgramArbitraries`, `PicArbitraries` | Generators for the compile, determinism, and name-mapping properties. |
| `FrontEndPerformanceTest.thousandLineProgram()` | Input for the translation performance test. |
| `CobcAvailability`, `RepoPaths` | `@Tag("cobc")` probe test and file lookup. |

The front end changes only where the translator needs information it drops today (Requirement 19, see "Front-end fixes").

## Part 1: GnuCOBOL ground truth

### Dev image

`Dockerfile.dev` in the repository root:

```dockerfile
FROM eclipse-temurin:21-jdk
RUN apt-get update \
 && apt-get install -y --no-install-recommends gnucobol3 \
 && rm -rf /var/lib/apt/lists/* \
 && cobc --version | head -n1 | grep -E 'cobc \(GnuCOBOL\) 3\.' \
 && useradd --create-home probe
USER probe
WORKDIR /work
```

`eclipse-temurin:21-jdk` is Ubuntu 24.04, where `gnucobol3` is GnuCOBOL **3.1.2** and the `gnucobol` metapackage depends on it (`gnucobol4`, a 4.0 early snapshot, also exists there and must not be installed). The local machine has 3.2.0, so the first task re-runs the existing table on 3.1.2 and records any difference (Requirement 2.8). The same base image and package go into the production `Dockerfile` in the web-app spec, so the verifier compares against the release recorded here. `tech.md` says "`gnucobol`, or `gnucobol3`"; task 1 changes it to name `gnucobol3` and warn about `gnucobol4`.

### Scripts

`scripts/cobc-run.sh <file.cbl>`:

1. `docker image inspect seance-cobc-dev` and, on failure, `docker build -t seance-cobc-dev -f Dockerfile.dev <repo-root>`.
2. `docker run --rm -i --network none -v "<abs dir>:/src:ro" seance-cobc-dev sh -c "$SCRIPT" sh "<file name>"`, where `$SCRIPT` is a fixed string that copies `/src/$1` into a temp dir, runs `cobc -x -o prog "$1"`, prints `COMPILE ERROR` (and the diagnostics to stderr) with exit 1 on failure, and otherwise `exec ./prog`. The file name is passed as a positional parameter (`$1`) and never spliced into the script text (Requirement 1.8).
3. stdin and stdout pass straight through; the exit status is the container's.

`scripts/cobc-run.ps1` does the same with `docker` arguments passed as an array. PowerShell pipelines re-encode text, so stdin is copied with `System.Diagnostics.Process` and raw `Stream.CopyTo`, keeping CR bytes intact (the ACCEPT CRLF probe depends on this).

`scripts/run-probes.sh` / `.ps1` loop over `verification/*.cbl` in name order, feed `<probe>.in` (or nothing), and either compare with `<probe>.expected` (print `PASS`/`FAIL` per probe, exit 1 on any `FAIL`) or, with `--record` / `-Record`, overwrite `<probe>.expected`.

`.gitattributes` gets `verification/*.in -text` and `verification/*.expected -text`, so Git never rewrites line endings in probe data.

### Probes

Each probe is a complete fixed-format program, at most about 40 lines, that DISPLAYs every value it checks between `[` `]` brackets (so trailing spaces are visible) with a label, for example `DISPLAY 'ADD-TO-2 [' WS-C ']'`. File names are `<row>-<topic>.cbl`, where `<row>` is the Verified_Table row (`T1`–`T9`) or a new row (`N1`…) added for the extra probes.

| Probe | Checks | Table row |
|---|---|---|
| `T1-display-unsigned.cbl` | `9(3)V99` = 12.5, `V99` = 0.5, `9(3)` = 7 | T1 |
| `T2-display-signed.cbl` | `S9(3)` = -5, +5, 0; `S9(3)V99` = -1.25; `SV99` = -0.5 | T2 |
| `T3-overflow.cbl` | high-order truncation for ADD, SUBTRACT, MULTIPLY, DIVIDE, COMPUTE | T3 |
| `T4-intermediate.cbl` | `1 / 3 * 3` into `9V99` (plain and ROUNDED); `10 / 3 * 3` into `S9V9`; `2 / 3` ROUNDED into `9V9` | T4 |
| `T5-divide-by-zero.cbl` | DIVIDE INTO, INTO GIVING, BY GIVING, COMPUTE with zero divisor; next statement still runs; exit status | T5 |
| `T6-accept-invalid.cbl` + `.in` | `abc`, `4.5x`, empty line, then EOF for numeric and alphanumeric | T6 |
| `T7-display-literal.cbl` | `12.50`, `-3`, `007`, `+4.0`, `0.5`, `ZERO`, `SPACES` | T7 |
| `T8-rounded-negative.cbl` | `-2.5` into `S9`, ROUNDED and truncated | T8 |
| `T9-accept-crlf.cbl` + `.in` (CRLF) | CRLF stripping; `12.345` → `9(3)V99`; `1234`; `-5` into unsigned | T9 |
| `N1-move-numeric.cbl` | MOVE high-order truncation (`12345` → `999`), decimal truncation (`1.239` → `9V99`, `-1.239` → `S9V99`), negative into unsigned, `-0.001` into `S9V99` (negative zero) | N1 |
| `N2-move-alnum.cbl` | `'ABCDEFG'` → `X(3)`; `'AB'` → `X(5)`; alnum item → shorter / longer item | N2 |
| `N3-move-to-alnum.cbl` | `9(5)` = 42 → `X(8)` and → `X(3)`; literal `007` and `42` → `X(5)`; `ZERO` and `SPACES` → `X(4)`; `ZERO` → numeric | N3 |
| `N4-rounded-half.cbl` | ROUNDED at .5: `2.5`, `-2.5`, `0.125` → `V99`, `-0.125` → `SV99`, `9.995` → `9V99` (carry into a dropped digit); ROUNDED on only the first of two ADD targets | N4 |
| `N5-unsigned-negative.cbl` | negative result into an unsigned field from ADD, SUBTRACT, MULTIPLY, DIVIDE, COMPUTE, with and without ROUNDED | N5 |
| `N6-roles-add.cbl` | `ADD a b TO c`, `ADD a b TO c d`, `ADD a b GIVING c`, `ADD a TO a b` (receiver is also an addend) | N6 |
| `N7-roles-subtract.cbl` | `SUBTRACT a b FROM c`, `SUBTRACT a b FROM c GIVING d`, `SUBTRACT a FROM a b` | N7 |
| `N8-roles-multiply.cbl` | `MULTIPLY a BY b`, `MULTIPLY a BY b GIVING c` (with `a` ≠ `b` so roles are visible in the result) | N8 |
| `N9-roles-divide.cbl` | the three DIVIDE forms with dividend ≠ divisor, plus ROUNDED | N9 |
| `N10-display-multi.cbl` | `DISPLAY` of literal + alnum item with trailing spaces + numeric item + numeric literal + `ZERO` + `SPACES`; `WITH NO ADVANCING` followed by another DISPLAY | N10 |
| `N11-alnum-compare.cbl` | `'AB' = 'AB  '`; item vs shorter literal; `'a' > 'B'` (ASCII); item `= ZERO` when it holds `'000'`; item `= SPACES`; `ZERO` vs `SPACES` | N11 |
| `N12-perform-times.cbl` | count changed inside the body; count item `9V9` = 2.7; signed count -3; count 0 | N12 |
| `N13-varying.cbl` | `PIC 9` control `FROM 1 BY 4 UNTIL I = 3` (1, 5, 9, then 13 → 3 stops); `FROM 2.7` into integer control; BY item changed in the body | N13 |
| `N14-value-alnum-long.cbl` | `PIC X(3) VALUE 'ABCDE'` | N14 |
| `N15-value-int-digits.cbl` | `PIC 99 VALUE 123` | N15 |
| `N16-value-decimals.cbl` | `PIC 9V9 VALUE 1.25` | N16 |
| `N17-value-negative-unsigned.cbl` | `PIC 9 VALUE -1` | N17 |
| `N18-power.cbl` | `2 ** 10`; `0 ** 0`; `1.5 ** 2` into `9V99`; `- 2 ** 2` (unary minus applies after `**`); `2 ** 100` into `9(18)`; `10 ** 40` into `9(5)` | N18 |
| `N19-accept-numeric.cbl` + `.in` | `+5`, ` 42 `, `.5`, `5.`, `007`, `1,5`, `--5`, `1e3`, a 20-digit number, `-0` | N19 |
| `N20-divide-in-condition.cbl` | `IF 1 / Z > 0` and `PERFORM ... UNTIL 1 / Z = 0` with `Z` = 0 | N20 |
| `N21-sign-conditions.cbl` | POSITIVE / NEGATIVE / ZERO and NOT forms on 0, -1, 1, on an expression, and `X = ZERO` for numeric `X` | N21 |
| `N22-control-flow.cbl` | fall-through order of paragraphs, PERFORM returning, statements after STOP RUN not run, GOBACK in a PERFORMed paragraph | N22 |

`verification/README.md` holds this table, the GnuCOBOL version, and the commands to run and record probes.

Rows `N1`–`N22` are added to the Verified_Table with snippet, output, and Status `VERIFIED`. Existing rows `T1`–`T9` get their Status changed to `VERIFIED` and, where 3.1.2 differs from 3.2.0, both outputs.

### Decisions that depend on probe results

The design is written for the expected outcome. Each item names the alternative the task must switch to if GnuCOBOL disagrees.

| Probe | Expected | Design consequence | If GnuCOBOL differs |
|---|---|---|---|
| N4 `9.995` → `9V99` ROUNDED | `0.00` (round first, then drop high-order digit) | `fit` rounds before truncating | Change the order in `fit`; update P2's oracle |
| N4 ROUNDED on one target | only that target rounds | per-target `store`/`storeRounded` | none expected |
| N1 `-0.001` → `S9V99` | `+0.00` | no negative zero | Add a sign flag to `CobolNumeric` (raise first: this is a model change) |
| N3 `9(5)`=42 → `X(3)` | `000` (digit string `00042`, left-justified, truncated on the right) | `digits()` returns all `i` digits | Adjust `digits()` |
| N3 literal `007` → `X(5)` | `007  ` | emitter uses the literal's spelling (Req 19.1) | Use `toPlainString()` instead |
| N6 `ADD A TO A B` | sum computed once, before any store | temp variable for multi-target ADD/SUBTRACT | Re-evaluate per target |
| N11 `ZERO` vs alnum | ZERO expands to `0`s of the other operand's length | emitter writes a literal of `n` zeros | Follow the observed expansion |
| N12 count `2.7`, `-3` | 2 iterations, 0 iterations | `timesCount` truncates, clamps at 0 | Adjust `timesCount` |
| N13 FROM `2.7` | control holds 2 | FROM stored with `store` | none expected |
| N14–N17 VALUE not fitting | `cobc` errors for N14, N15, N16; N17 warning or error | Validator rejects each case cobc rejects (Req 19.3); runtime truncates the rest with a warning (Req 19.4) | Move each case between the two lists |
| N18 `0 ** 0` | 1 | `power` returns 1 | Follow the table |
| N18 `2 ** 100`, `10 ** 40` | high-order truncation as for other results | `power` exact; store truncates | If GnuCOBOL raises a size error, `power` throws `SizeError` above the observed digit limit |
| N19 numeric forms | `+5` → 5, ` 42 ` → 42, `.5`, `5.` valid; `1,5`, `--5`, `1e3` → 0; 20 digits → low-order digits kept | `CobolIO.parseNumeric` regex `[+-]?(\d+\.?\d*|\.\d+)` after trimming spaces | Change the accepted grammar |
| N20 division by zero in a condition | **unknown** | none yet | **Stop and ask the user** (Req 2.9) before task 8.3. Options: follow a deterministic GnuCOBOL rule (for example the condition is false), or reject division inside conditions with `UnsupportedFeatureException` (a subset reduction, which needs the user's approval). |

### Probe results (recorded 2026-12-04, GnuCOBOL 3.2.0 in the Dev_Image)

These results replace the matching "Expected" text in the table above and in the sections below. Where the two disagree, this section and `cobol-semantics.md` win.

- **N4, N1, N3, N11, N13, N21, N22**: as expected.
- **N6 `ADD A TO A B`**: GnuCOBOL re-reads the addend for each receiving field (Q = 5 + new P = 11). No `sum` temporary: each receiving field gets `t.store(t.value().add(<sum of the addends, read now>))`. N6b: the addends are summed first (`ADD A B TO C` with C = 5 unsigned, A = -10, B = 10 gives 05).
- **N12**: the count is read once; negative and zero counts run zero times. A decimal item or literal count is a cobc error (N12b, N12c), so the Validator rejects it and `timesCount` only has to clamp negatives.
- **N14–N16**: cobc accepts them with a warning (`value size exceeds data size`) and stores the truncated value (`ABC`, `23`, `1.2`). Only N17 (`VALUE -1` on an unsigned item) is rejected. The emitter keeps the constructor's store rules and adds a warning.
- **N18c**: unary minus binds tighter than `**`. The parser is changed so `- X ** 2` is `Pow(UnaryMinus(X), 2)`; `UnaryMinus(Pow(...))` then only arises from `- (X ** 2)`, and the printer parenthesizes accordingly.
- **N18d, N18e**: `integer literal ** integer literal` (also over a constant integer expression) is folded by cobc in signed 64-bit arithmetic that wraps. Identifiers and decimal literals give exact results. The `ExpressionEmitter` folds such a power at translation time with `long` arithmetic; `CobolMath.power` stays exact.
- **N19, N19b, N19c, T6, T9**: `CobolIO.acceptInto(CobolNumeric)` cuts the line to `i + d` characters, removes spaces, commas and `\r`, then applies `[+-]?(\d+\.?\d*|\.\d+)` (otherwise zero). Only `\n` is stripped from a line (Linux keeps `\r`).
- **N20 family**: inconsistent. Decision (user, option 1): the Validator rejects a division in a condition unless the divisor is a single non-zero numeric literal (`UnsupportedFeatureException` at the divisor). The emitter has no special case.

## Part 2: seance-runtime

Package `dev.seance.runtime`, no dependencies. Every public class is `final`. Nothing here uses `double` or `float`.

### CobolNumeric

```java
public final class CobolNumeric implements Comparable<CobolNumeric> {
    public CobolNumeric(int integerDigits, int decimalDigits, boolean signed);                  // value 0
    public CobolNumeric(int integerDigits, int decimalDigits, boolean signed, String initial);  // decimal text
    public CobolNumeric(int integerDigits, int decimalDigits, boolean signed, BigDecimal initial);

    public void store(BigDecimal value);          // truncating store
    public void storeRounded(BigDecimal value);   // ROUNDED store
    public BigDecimal value();                    // scale == decimalDigits
    public String display();                      // DISPLAY form
    public String digits();                       // digit string for MOVE to alphanumeric
    public int signum();
    public int integerDigits();  public int decimalDigits();  public boolean signed();
    public int compareTo(CobolNumeric other);     // by value
    public String toString();                     // == display()

    /** The pure store function; store/storeRounded call it. */
    public static BigDecimal fit(BigDecimal x, int i, int d, boolean signed, boolean rounded);
}
```

Constructor validation: `i >= 0`, `d >= 0`, `1 <= i + d <= 18`, otherwise `IllegalArgumentException`. `equals`/`hashCode` are not overridden (fields are mutable storage, compared through `compareTo` or `value()`).

**Store rule** `fit(x, i, d, signed, rounded)` (cobol-semantics "Storing", rows T3, T8, N1, N4, N5):

1. `r = x.setScale(d, rounded ? RoundingMode.HALF_UP : RoundingMode.DOWN)`. `HALF_UP` in `BigDecimal` rounds half away from zero, matching T8 (`-2.5` → `-3`).
2. `r = r.remainder(BigDecimal.TEN.pow(i))`. `remainder` truncates toward zero and keeps the dividend's sign, so it keeps the low-order `i` integer digits with their sign (`105` → `5` for `PIC 99`; `-105` → `-5`). With `i = 0`, `10^0 = 1` and only the fraction remains.
3. If `!signed`, `r = r.abs()` (N5).
4. `r = r.setScale(d)` (exact; `remainder` can return a different scale). If `r.signum() == 0`, return `BigDecimal.ZERO.setScale(d)` so a zero always has one representation. `BigDecimal` has no negative zero, and `display()` takes the sign from `signum()`, so `-0.001` into `S9V99` displays `+0.00` (N1).

Rounding happens before high-order truncation, so `9.995` ROUNDED into `9V99` gives `10.00` and then `0.00` (N4).

**DISPLAY rule** (T1, T2):

```
display() = sign + intPart + fracPart
  sign     = signed ? (signum() < 0 ? "-" : "+") : ""
  digits   = value().abs().unscaledValue().toString(), left-padded with '0' to i + d characters
  intPart  = digits[0, i)
  fracPart = d > 0 ? "." + digits[i, i + d) : ""
```

Examples: `9(3)V99` = 12.5 → `012.50`; `V99` = 0.5 → `.50`; `S9(3)` = -5 → `-005`, 0 → `+000`; `S9(3)V99` = -1.25 → `-001.25`. Length is always `i + d + (d > 0 ? 1 : 0) + (signed ? 1 : 0)`.

**digits()**: `intPart` above, without sign or point. The Validator allows MOVE to alphanumeric only from unsigned integer items, so `digits()` is only called on items with `d = 0` and no sign; it still works for any item.

### CobolAlphanumeric

```java
public final class CobolAlphanumeric {
    public CobolAlphanumeric(int length);                   // all spaces
    public CobolAlphanumeric(int length, String initial);   // stored with the store rule
    public void store(String text);                         // left-justify, pad / truncate on the right
    public void fill(char c);                               // SPACES -> ' ', ZERO -> '0'
    public String value();                                  // always length() characters
    public String display();                                // == value()
    public int length();
    public String toString();                               // == value()
    public static int compare(String a, String b);          // space-padded, by char code
}
```

`store(t)`: `t.length() >= n` → `t.substring(0, n)`; otherwise `t` followed by `n - t.length()` spaces. `compare(a, b)`: pad the shorter with spaces to the longer length, then compare `char` by `char`; returns negative, zero, or positive. Because ISO-8859-1 maps each byte to one `char` with the same code (see CobolIO), this is the byte-wise ASCII comparison GnuCOBOL uses (N11).

### CobolIO

```java
public final class CobolIO {
    public static void display(Object... operands);
    public static void displayNoAdvancing(Object... operands);
    public static void acceptInto(CobolNumeric target);
    public static void acceptInto(CobolAlphanumeric target);
    public static void bind(InputStream in, OutputStream out);   // tests and harnesses only

    static Optional<BigDecimal> parseNumeric(String line);      // package-private, unit tested
}
```

- One static `BufferedReader` over `System.in` and one `PrintStream` over `System.out`, both ISO-8859-1 and created lazily; `bind` replaces both. Synchronisation is not needed: generated programs are single-threaded, and every child JVM runs one program.
- `display` writes, for each operand, `CobolNumeric.display()`, `CobolAlphanumeric.display()`, or the `String` itself (literals are passed as `String`), then `\n`, then flushes. Any other operand type is an `IllegalArgumentException` (an emitter bug). `displayNoAdvancing` omits the `\n`.
- `readLine()` reads bytes up to and including `\n`; strips the `\n` and then one `\r` before it (T9). It returns empty at EOF. A bare `\r` is kept as data, matching the T9 rule as written; N19 confirms nothing else.
- `acceptInto(CobolNumeric)`: at EOF, `store(0)`; otherwise `parseNumeric(line)` → `store(v)`, or `store(0)` when invalid or empty (T6). `parseNumeric` trims spaces (only `' '`), then matches `[+-]?(\d+(\.\d*)?|\.\d+)` (N19 may change this), and returns the `BigDecimal`.
- `acceptInto(CobolAlphanumeric)`: at EOF, `fill(' ')`; otherwise `store(line)` (T6).

### CobolMath, StopRun, SizeError

```java
public final class CobolMath {
    public static final BigDecimal ZERO;                                  // BigDecimal.ZERO
    public static BigDecimal decimal(String literal);                     // new BigDecimal(literal)
    public static BigDecimal divide(BigDecimal dividend, BigDecimal divisor); // throws SizeError on 0
    public static BigDecimal power(BigDecimal base, long exponent);       // exponent >= 0
    public static long timesCount(BigDecimal count);                      // truncate, clamp to [0, Long.MAX_VALUE]
}

public final class StopRun extends RuntimeException {        // no stack trace, no message
    public static void raise() { throw INSTANCE; }
}

public final class SizeError extends RuntimeException { }    // no stack trace
```

- `divide`: `divisor.signum() == 0` → `throw new SizeError()`; otherwise `dividend.divide(divisor, new MathContext(38, RoundingMode.DOWN))`. 38 significant digits truncated reproduces T4 (`1/3*3` → `0.99`, `10/3*3` → `9.9`) and is far more than the 18 digits a field can hold.
- `power`: `base.pow((int) exponent)` when the exponent fits in an `int` and the result stays within a size limit set from N18; otherwise the N18 rule. `0 ** 0` returns 1 (N18).
- `StopRun` is a singleton created with `super(null, null, false, false)`: no stack trace, no suppression, cheap to throw. `raise()` is a method rather than a `throw` statement, so javac treats the code after `StopRun.raise()` as reachable and statements that follow STOP RUN still compile (Requirement 13.5).
- `SizeError` is created per throw (also without a stack trace) and never escapes a generated statement except as described for N20.

Generated code never names `BigDecimal`: values come from `CobolMath.decimal`, `CobolMath.ZERO`, and `value()`, and arithmetic uses `BigDecimal`'s own methods on them. That keeps the only import `dev.seance.runtime.*`.

## Part 3: seance-core translation

New classes (all added to `structure.md`):

```
dev.seance.core
├── Seance                  facade: translate(String) -> TranslationResult
├── TranslationResult       record(javaSource, className, nameMap, warnings)
├── TranslationException    extends SeanceException
└── translate
    ├── NameMapper           COBOL names -> Java identifiers; JavaNames (local names, fresh names)
    ├── JavaNames            result of NameMapper: class, field, method names; reserved set; warnings
    ├── JavaEmitter          Program + JavaNames -> Java source
    ├── ExpressionEmitter    Expression / Condition -> Java expression text
    ├── SourceWriter         indentation, comment escaping, string literal escaping
    ├── MethodSplitter       splits statement lists that are too large for one method
    ├── JavaCompilation      in-process javac
    ├── CompilationResult    record(success, outputDirectory, diagnostics) implements AutoCloseable
    └── CompilerDiagnostic   record(kind, line, column, message)
```

### NameMapper

```java
public final class NameMapper {
    public JavaNames map(Program program, SymbolTable symbols);
}

public final class JavaNames {
    public String className();
    public String field(String cobolName);           // elementary items only
    public String method(String paragraphName);
    public String procedureStartMethod();             // "procedureStart" (always reserved)
    public SequencedMap<String, String> nameMap();    // COBOL name -> Java name, declaration order
    public List<String> warnings();
    public String freshMethod(String base);           // helper methods from MethodSplitter
    public LocalScope locals();                       // loop counters and temporaries
}
```

**Base mapping** (`base(name, upperFirst)`):

1. Split the upper-case COBOL name on `-`, dropping empty parts (`WS--A` → `WS`, `A`).
2. Lower-case each part; capitalize the first character of every part after the first, and of the first part too when `upperFirst` (class names).
3. Join. The result contains only ASCII letters and digits, because COBOL words contain only letters, digits, and hyphens.
4. Leading digit: prefix `p` (paragraph), `f` (field), or `P` (class).

Examples: `WS-CUST-BAL` → `wsCustBal`; `CALC-INTEREST` → `calcInterest`; `100-MAIN` → `p100Main`; `SIMPLE-INTEREST` → `SimpleInterest`; `A-1` → `a1`.

**Reserved names.** Member names: every Java keyword, `true`, `false`, `null`, the contextual keywords `var`, `yield`, `record`, `sealed`, `permits`, and `when` (legal in some positions, but confusing to read); the generated members `main`, `run`, `procedureStart`; and the `Object` methods `equals`, `hashCode`, `toString`, `getClass`, `notify`, `notifyAll`, `wait`, `clone`, `finalize`. Class names: Java keywords and the runtime and `java.lang` types the program refers to (`String`, `Object`, `CobolNumeric`, `CobolAlphanumeric`, `CobolIO`, `CobolMath`, `StopRun`, `SizeError`).

**Resolution, in this fixed order** (determinism comes from the order, not from hashing):

1. Class name from PROGRAM-ID. If it is one of the reserved type names, append `Program` (`STRING` → `StringProgram`). A PascalCase name can never equal a Java keyword, because keywords are lower case.
2. Every elementary item in declaration order (depth-first, as `SymbolTable` sees them), then every paragraph in source order, all in one member namespace:
   - `candidate = base(name)`; if it is a keyword or literal, `candidate += "_"` (`CLASS` → `class_`).
   - If `candidate` is in the taken set (reserved members plus every name chosen so far), try `candidate_2`, `candidate_3`, … and take the first free one.
   - Add the result to the taken set and to `nameMap`. Record a warning when step 2 or 3 changed the name, e.g. `"Paragraph RUN is named run_2 in Java (run is reserved)"`.
3. Helper methods (`freshMethod`) and locals (`LocalScope`) are resolved later against the same taken set, so they can never collide with fields or methods.

**Why distinct COBOL names always get distinct Java names.** Every result is checked against the taken set, which contains every earlier result, and a suffix is added until it is free. Two different COBOL names can only meet at the same candidate; the second one then gets a suffix. Suffixed names cannot later clash with a base name in a way that goes unnoticed, because base names are checked against the same set. Property P7 tests this on generated name sets that are dense in collisions (`A-1`/`A1`, `WS--X`/`WS-X`, keywords, reserved members).

**Local names.** `LocalScope` hands out names for `for` counters (`i`, `j`, `k`, `i4`, `i5`, …), their limits (counter + `Max`: `iMax`), and multi-target temporaries (`sum`, `sum2`, …), skipping any name in the taken set. Nested loops get the next counter, so a loop never shadows an enclosing loop variable (which javac rejects) or a field (which would silently change which variable the body reads).

### JavaEmitter: class layout

For `simple-interest.cbl` the emitter produces (abridged):

```java
import dev.seance.runtime.*;

/**
 * Translated from COBOL program SIMPLE-INTEREST by Séance.
 */
public final class SimpleInterest {

    // L12: 01 WS-LOAN (group)
    // L13: 05 WS-PRINCIPAL PIC 9(7)V99 VALUE ZERO
    private final CobolNumeric wsPrincipal = new CobolNumeric(7, 2, false);
    // L14: 05 WS-RATE PIC 99V99 VALUE ZERO
    private final CobolNumeric wsRate = new CobolNumeric(2, 2, false);
    ...
    // L20: 77 WS-TITLE PIC X(20) VALUE 'SIMPLE INTEREST'
    private final CobolAlphanumeric wsTitle = new CobolAlphanumeric(20, "SIMPLE INTEREST");

    public static void main(String[] args) {
        try {
            new SimpleInterest().run();
        } catch (StopRun stop) {
            // STOP RUN or GOBACK ended the program.
        }
    }

    /** Runs the paragraphs in source order, as COBOL falls through from one to the next. */
    private void run() {
        mainPara();
    }

    // L22: MAIN-PARA.
    private void mainPara() {
        // L23: DISPLAY WS-TITLE
        CobolIO.display(wsTitle);
        // L24: DISPLAY 'PRINCIPAL: ' WITH NO ADVANCING
        CobolIO.displayNoAdvancing("PRINCIPAL: ");
        // L25: ACCEPT WS-PRINCIPAL
        CobolIO.acceptInto(wsPrincipal);
        ...
        // L30: COMPUTE WS-INTEREST ROUNDED = WS-PRINCIPAL * WS-RATE * WS-YEARS / 100
        wsInterest.storeRounded(CobolMath.divide(
                wsPrincipal.value().multiply(wsRate.value()).multiply(wsYears.value()),
                CobolMath.decimal("100")));
        ...
        // L35: STOP RUN
        StopRun.raise();
    }
}
```

The division by the literal `100` cannot be a size error, so this COMPUTE has no `try`/`catch` (see "Division by zero").

Layout rules:

- Order: import, class Javadoc, fields (in declaration order, group items as comments), `main`, `run`, `procedureStart` (if any), paragraph methods in source order, then helper methods from `MethodSplitter`, each placed right after the method it was split from.
- Field comment: `// L<line>: <level> <NAME> PIC <pic> [VALUE <value>]`, rebuilt from the `DataItem` in normalized form (the AST does not keep the source text of data entries). A group item gets `// L<line>: <level> <NAME> (group)`.
- Field initializer: `CobolNumeric(i, d, signed)` for no VALUE or ZERO; `CobolNumeric(i, d, signed, "<plain value>")` for a numeric VALUE; `CobolAlphanumeric(n)` for no VALUE or SPACES; `CobolAlphanumeric(n, "<text>")` for a string VALUE, and for ZERO a string of `n` `'0'`s.
- Statement comment: `// L<line>: <statementText>` (Requirement 8.7), passed through `SourceWriter.comment`, which replaces `\` with `\\` (so `\u0041` in COBOL text cannot become a Unicode escape, JLS 3.3) and any control character with `?`.
- String literals: `SourceWriter.javaString` writes `\"` and `\\` for quote and backslash, `\b \t \n \f \r` for those controls, three-digit octal escapes (`\001`) for the other characters below `0x20`, and `\u00XX` for `0x7F`–`0xFF`. Unicode escapes are never used below `0x7F`, because javac processes them before lexing and `\u000a` or `\u0022` would break the literal. Non-ASCII source characters are first turned into their UTF-8 bytes (one ISO-8859-1 `char` per byte) with a warning (Requirement 16.4), so every `char` in a generated string literal is below `0x100` and CobolIO writes the same bytes GnuCOBOL does.
- Indentation 4 spaces, continuation 8 spaces, `\n` line endings, one blank line between members, wrap long argument lists at 100 columns at a `,` or before a `.` method call. Wrapping is cosmetic and deterministic.

### Statement mapping

Notation: `v(x)` is the Java expression for the value of operand `x` (`wsA.value()` for an item, `CobolMath.decimal("1.5")` for a literal, `CobolMath.ZERO` for ZERO). `put(t, e)` is `t.storeRounded(e)` when the target has ROUNDED, else `t.store(e)`. Every example is preceded by its `// L<n>:` comment in real output; the comment is left out below.

**MOVE** (Requirement 9; T3, N1–N3)

| Source → target | Java |
|---|---|
| numeric item / literal / ZERO → numeric | `wsB.store(wsA.value());` · `wsB.store(CobolMath.decimal("12.5"));` · `wsB.store(CobolMath.ZERO);` |
| alnum item / literal → alnum | `wsName.store(wsOther.value());` · `wsName.store("DONE");` |
| SPACES / ZERO → alnum | `wsName.fill(' ');` · `wsName.fill('0');` |
| unsigned integer item → alnum | `wsText.store(wsCount.digits());` |
| unsigned integer literal → alnum | `wsText.store("007");` (the literal's spelling, Requirement 19.1) |
| several targets | one store per target, in source order, each reading the source again. Moving an item to itself changes nothing, so re-reading the source gives the same result as reading it once. |

**ADD / SUBTRACT / MULTIPLY / DIVIDE** (Requirement 10; T3, N4–N9). `sum(a, b, …)` is `v(a).add(v(b))…`.

| COBOL | Java |
|---|---|
| `ADD A B TO C` | `wsC.store(wsC.value().add(wsA.value().add(wsB.value())));` |
| `ADD A B TO C ROUNDED D` | `{ var sum = wsA.value().add(wsB.value());`<br>`  wsC.storeRounded(wsC.value().add(sum));`<br>`  wsD.store(wsD.value().add(sum)); }` |
| `ADD A B GIVING C` | `wsC.store(wsA.value().add(wsB.value()));` |
| `SUBTRACT A B FROM C` | `wsC.store(wsC.value().subtract(wsA.value().add(wsB.value())));` |
| `SUBTRACT A FROM B GIVING C` | `wsC.store(wsB.value().subtract(wsA.value()));` |
| `MULTIPLY A BY B` | `wsB.store(wsA.value().multiply(wsB.value()));` |
| `MULTIPLY A BY B GIVING C` | `wsC.store(wsA.value().multiply(wsB.value()));` |
| `DIVIDE A INTO B` | `wsB.store(CobolMath.divide(wsB.value(), wsA.value()));` (inside the size-error `try`) |
| `DIVIDE A INTO B GIVING C` | `wsC.store(CobolMath.divide(wsB.value(), wsA.value()));` |
| `DIVIDE A BY B GIVING C` | `wsC.store(CobolMath.divide(wsA.value(), wsB.value()));` |

With one sending operand the sum is that operand (`wsC.value().add(wsA.value())`). The temporary is used only when there are several receiving fields, so the sum is evaluated once, before any field changes (N6: `ADD A TO A B`).

**COMPUTE** (Requirement 10.6; T4, N18). Expressions map node by node:

| AST | Java |
|---|---|
| `NumberLiteral` | `CobolMath.decimal("<value.toPlainString()>")` |
| `Identifier` | `wsX.value()` |
| `FigurativeOperand(ZERO)` | `CobolMath.ZERO` |
| `UnaryMinus(e)` | `e.negate()` |
| `BinaryOp(ADD/SUB/MUL, l, r)` | `l.add(r)` / `l.subtract(r)` / `l.multiply(r)` |
| `BinaryOp(DIV, l, r)` | `CobolMath.divide(l, r)` |
| `BinaryOp(POW, l, n)` | `CobolMath.power(l, n)` (`n` is a non-negative integer literal, checked by the Validator) |

Every Java operand is a method-call chain, and `.` binds tighter than anything else, so the AST's grouping carries over without added parentheses: `(A + B) * C` → `wsA.value().add(wsB.value()).multiply(wsC.value())`; `A + B * C` → `wsA.value().add(wsB.value().multiply(wsC.value()))`. Then `put(target, e)`.

**Division by zero** (Requirement 10.8; T5). `CobolMath.divide` throws `SizeError`. A DIVIDE or COMPUTE whose evaluation contains a division by anything other than a non-zero literal is wrapped:

```java
// L41: DIVIDE WS-COUNT INTO WS-TOTAL
try {
    wsTotal.store(CobolMath.divide(wsTotal.value(), wsCount.value()));
} catch (SizeError ignored) {
    // Division by zero: WS-TOTAL keeps its value, as in GnuCOBOL.
}
```

The store happens only after the whole expression has been evaluated, so a `SizeError` anywhere in it leaves the field unchanged. Divisions inside conditions follow the N20 decision.

**DISPLAY / ACCEPT** (Requirement 9.6–9.7; T7, N10)

| COBOL | Java |
|---|---|
| `DISPLAY 'TOTAL: ' WS-TOTAL` | `CobolIO.display("TOTAL: ", wsTotal);` |
| `DISPLAY 12.50 -3 ZERO SPACES` | `CobolIO.display("12.50", "-3", "0", " ");` (literal spelling, T7) |
| `DISPLAY 'X' WITH NO ADVANCING` | `CobolIO.displayNoAdvancing("X");` |
| `ACCEPT WS-RATE` | `CobolIO.acceptInto(wsRate);` |

**IF and conditions** (Requirement 11; N11, N21)

```java
// L27: IF WS-HOURS > 40
if (wsHours.value().compareTo(CobolMath.decimal("40")) > 0) {
    ...
} else {
    ...
}
```

| Condition | Java |
|---|---|
| numeric `L op R` | `v(L).compareTo(v(R)) op 0` with `op` ∈ `== != > < >= <=` |
| alphanumeric `L op R` | `CobolAlphanumeric.compare(s(L), s(R)) op 0`, where `s` is `wsX.value()`, a string literal, `" "` for SPACES, or a literal of `n` `'0'`s for ZERO (`n` = length of the other operand) |
| `X IS [NOT] POSITIVE / NEGATIVE / ZERO` | `v(X).signum() > 0` / `< 0` / `== 0`; NOT gives `<= 0` / `>= 0` / `!= 0` |
| `NOT c` | `!(c)` |
| `a AND b`, `a OR b` | `a && b`, `a \|\| b`; an `Or` operand of `And` gets parentheses |

A relational is alphanumeric when either side is an alphanumeric item, an alphanumeric literal, or SPACES; otherwise it is numeric (the Validator guarantees no mixed comparisons). Java's `!` > `&&` > `||` precedence matches COBOL's NOT > AND > OR, so only `And` over `Or` needs parentheses. An empty THEN branch gives `if (c) {` followed by `}`; the `else` block appears only when the ELSE branch is non-empty.

**PERFORM** (Requirement 12; N12, N13)

| COBOL | Java |
|---|---|
| `PERFORM CALC` | `calc();` |
| `PERFORM CALC 3 TIMES` | `for (int i = 0; i < 3; i++) {` `calc();` `}` |
| `PERFORM CALC WS-N TIMES` | `for (long i = 0, iMax = CobolMath.timesCount(wsN.value()); i < iMax; i++) {` `calc();` `}` |
| `PERFORM CALC UNTIL WS-X > 10` | `while (!(wsX.value().compareTo(CobolMath.decimal("10")) > 0)) {` `calc();` `}` |
| `PERFORM CALC VARYING WS-I FROM 1 BY WS-STEP UNTIL WS-I > 10` | see below |
| inline `PERFORM ... END-PERFORM` | the same loop with the translated body instead of the call |

A literal count is emitted as an `int` literal after `timesCount` has been applied at translation time (so `PERFORM 0 TIMES` gives `i < 0`). The `iMax` initializer runs once, before the first iteration, so changes to `WS-N` in the body do not change the count (N12).

```java
// L50: PERFORM VARYING WS-I FROM 1 BY WS-STEP UNTIL WS-I > 10
wsI.store(CobolMath.decimal("1"));
while (!(wsI.value().compareTo(CobolMath.decimal("10")) > 0)) {
    // L51: ADD WS-I TO WS-TOTAL
    wsTotal.store(wsTotal.value().add(wsI.value()));
    wsI.store(wsI.value().add(wsStep.value()));
}
```

**How VARYING applies the store rules on every step.** The control variable is a `CobolNumeric` field, not a Java local. Both the initial value and every increment go through `store`, which applies `fit`, so the loop sees exactly the truncated value COBOL sees. With `PIC 9`, `FROM 1 BY 4` stores 1, 5, 9, then `13` is stored as `3`, and `UNTIL WS-I = 3` ends the loop (N13). The BY operand is read with `wsStep.value()` at each step, so a body that changes it changes the next step, as in COBOL. The UNTIL test runs before each iteration, matching the default `WITH TEST BEFORE`.

**STOP RUN, GOBACK, CONTINUE** (Requirement 13)

| COBOL | Java |
|---|---|
| `STOP RUN`, `GOBACK` | `StopRun.raise();` |
| `CONTINUE` | the comment only |

### Fall-through and STOP RUN

COBOL runs the PROCEDURE DIVISION from the top: the leading statements, then every paragraph in source order, unless a STOP RUN or GOBACK ends the run. A PERFORM runs one paragraph and returns to the statement after the PERFORM. The generated class models this directly:

- `run()` calls `procedureStart()` (if there are leading statements) and every paragraph method, in source order. This is the fall-through.
- A `PERFORM X` statement calls `x()`, which runs X's statements and returns. Because the Validator rejects recursive PERFORM and the subset has no GO TO, a paragraph method never needs to know whether it was entered by fall-through or by PERFORM.
- `StopRun.raise()` throws the `StopRun` singleton. It unwinds through every active paragraph method and loop, skipping all remaining statements, and `main` catches it and returns normally, so the JVM exits with status 0. A program that never executes STOP RUN returns from `run()` and also exits normally (Requirement 13.3).
- `SizeError` is caught at the statement that caused it and never reaches `main`.

Unhandled exceptions other than `StopRun` (an emitter or runtime bug) propagate out of `main`, so the JVM exits non-zero and the equivalence checker reports the run as failed instead of passing silently.

### Large methods

The JVM limits a method to 64 KB of bytecode. `MethodSplitter` estimates each statement's bytecode size with fixed weights (about 12 bytes per operand reference, 10 per arithmetic call, 30 per statement, plus nested bodies) and keeps every emitted method under an estimated 30 KB, which leaves a wide margin.

- A statement list (paragraph body, IF branch, or inline PERFORM body) whose estimate exceeds the limit is cut into consecutive chunks; each chunk after the first becomes a `private void <method>Part2()`, `Part3`, … (names from `JavaNames.freshMethod`), and the original list calls them in order. Nested lists are split first, innermost outwards.
- This preserves behaviour because generated statements share no locals: COBOL data lives in fields, loop counters are scoped to their own `for`, and temporaries to their own block. `StopRun` and `SizeError` propagate through the extra call exactly as through inline code.
- A single statement whose own estimate exceeds the limit (for example a DISPLAY with thousands of operands) raises `TranslationException("Statement too large to translate: …", line, column)` (Requirement 15.4).

The samples and the 1,000-line performance program never trigger splitting; a unit test with a 5,000-statement paragraph does.

### JavaCompilation

```java
public final class JavaCompilation {
    public JavaCompilation(Path runtimeClasspathEntry);
    public CompilationResult compile(String className, String javaSource);
}

public record CompilationResult(boolean success, Path outputDirectory,
                                List<CompilerDiagnostic> diagnostics) implements AutoCloseable {
    public void close();   // deletes outputDirectory recursively; idempotent
}

public record CompilerDiagnostic(String kind, long line, long column, String message) {}
```

- `ToolProvider.getSystemJavaCompiler()`; `null` → `IllegalStateException("A JDK is required to compile generated Java (javax.tools.JavaCompiler is unavailable)")`.
- Source is an in-memory `SimpleJavaFileObject` named `<className>.java`; output goes to `Files.createTempDirectory("seance-javac-")`.
- Options: `--release 21`, `-classpath <runtime entry>`, `-proc:none`, `-implicit:none`, `-Xlint:none`, `-nowarn`, `-encoding UTF-8`. The classpath contains only the runtime entry (Requirement 14.1); the default `--release 21` system modules stay available, which `java.lang` and `java.math` need.
- Diagnostics are collected with a `DiagnosticCollector`; only `ERROR` diagnostics make `success` false, but all are returned.
- The compile runs on a new thread with a 64 MB stack (`new Thread(null, task, "seance-javac", 64L << 20)`), joined by the caller. The front end allows expression and condition trees 250 levels deep, which become method-call chains javac compiles recursively (Requirement 14.6).
- On failure the output directory is still returned and deleted on `close()`.
- `JavaCompilation` is stateless apart from the runtime path and is safe to use from several threads (each call has its own file manager and directory).

### Seance facade, results, and errors

```java
public final class Seance {
    public static TranslationResult translate(String cobolSource);
}

public record TranslationResult(String javaSource, String className,
                                SequencedMap<String, String> nameMap, List<String> warnings) {}
```

`translate` runs `FrontEnd.parse` → `Validator.validate` → `NameMapper.map` → `JavaEmitter.emit`. `ParseException` and `UnsupportedFeatureException` from the first two stages propagate unchanged (Requirement 15.3). The last two stages run inside a boundary like `FrontEnd.guarded`: a `SeanceException` passes through; any other `RuntimeException` or `Error` becomes `TranslationException("Internal error while translating …", line, column, cause)`, with the position of the statement the emitter was on (tracked in a field updated before each statement), else line 1 and column 1. `StackOverflowError` cannot occur in practice because the AST depth is bounded at 250, but the boundary covers it anyway.

`nameMap` is an unmodifiable `LinkedHashMap` view (elementary items in declaration order, then paragraphs), and `warnings` an unmodifiable list. Warnings come from `NameMapper` (renamed identifiers), from VALUE clauses accepted with truncation (Requirement 19.4), and from non-ASCII literals (Requirement 16.4).

The 50 KB source limit and the semaphore belong to the web app; `translate` itself accepts any string.

### Front-end fixes (Requirement 19)

| Change | Why | Effect on `cobol-parser` code |
|---|---|---|
| `NumberLiteral` gets a `String text` component (the token's `raw` spelling); the existing `(BigDecimal)` and `(BigDecimal, int, int)` constructors set `text = value.toPlainString()` | DISPLAY of a literal prints it as written (`007`, `+4.0`, T7), and MOVE of `007` to alphanumeric needs the digits as written (N3) | `ExpressionParser.numberLiteral` passes `t.raw()`; `CobolPrinter` prints `text`; `AstEquality` keeps comparing `value` (so `007` and `7` stay structurally equal and the round-trip property is unchanged) |
| `Validator.movableToAlphanumeric` rejects a literal whose `text` starts with `+` or `-` | `cobol-semantics.md` allows only unsigned integer literals; `+5` is signed. Listed as a known limitation in `MEMORY.md` | One new `ValidatorTest` case |
| VALUE-fits-PIC check in `Validator` for the N14–N17 cases that cobc rejects; translation warning plus `fit`/`store` truncation for cases cobc accepts | The generated field must start with the same value as the COBOL field | New `ValidatorTest` cases; `ProgramArbitraries.fitting` already produces fitting values |

`ProgramArbitraries` keeps working through the old constructors. A test that asserted a now-changed behaviour is updated and the change noted in `CHANGELOG.md`.

## Correctness properties

Each property is one jqwik `@Property` method with at least 100 tries (the default `tries = 100` unless stated), tagged in its Javadoc as **Feature: java-translator, Property N: …**. `x` ranges over `BigDecimal` values built from a random unscaled `BigInteger` of up to 40 digits and a scale from -5 to 25, with edge cases 0, ±0.5 units, ±(10^i − 1), and values exactly at 10^i. PICs come from a `NumericPics` arbitrary: `i, d ≥ 0`, `1 ≤ i + d ≤ 18`, `signed` random.

| # | Property | Class |
|---|---|---|
| P1 | **Store invariants.** For any `x` and any PIC, after `store(x)` or `storeRounded(x)`: `value().scale() == d`; `value().abs() < 10^i`; `value() >= 0` if unsigned; `value()` is not a non-canonical zero (`signum() == 0` implies `value().equals(ZERO.setScale(d))`). | `CobolNumericProperties` |
| P2 | **Store oracle.** For any `x`, PIC, and rounding flag, `fit(x, …)` equals `ReferenceStore.fit(x.toPlainString(), …)`, an independent implementation in test code that works on the decimal string: split sign, integer and fraction digits; pad or cut the fraction to `d` digits; for ROUNDED, add one unit in the last place by decimal-digit carry when the first dropped digit is ≥ 5; keep the last `i` integer digits; drop the sign if unsigned or all digits are zero. It uses no `BigDecimal` arithmetic and no `CobolNumeric` code. | `CobolNumericProperties` |
| P3 | **Idempotence.** For any `x` and PIC, storing `value()` again (with or without ROUNDED) leaves `value()` and `display()` unchanged. | `CobolNumericProperties` |
| P4 | **ROUNDED vs truncation.** For any `x` and PIC, with `t = fit(x, …, false)` and `r = fit(x, …, true)`: whenever `|x| < 10^i − 1` (so neither result loses a high-order digit), `|r − t| ≤ 10^−d`, and `r − t` is zero or one unit with the sign of `x` (before the unsigned rule); and in every case `r` equals `x.setScale(d, HALF_UP)` followed by the high-order and unsigned rules, the HALF_UP rule confirmed by T8 and N4. | `CobolNumericProperties` |
| P5 | **DISPLAY length.** For any `x` and PIC, `display().length() == i + d + (d > 0 ? 1 : 0) + (signed ? 1 : 0)` (the point is shown per T1; the sign per T2), and `display()` matches `[+-]?\d{i}(\.\d{d})?` with the sign exactly when signed. For any string and `n`, `CobolAlphanumeric.display().length() == n`. | `CobolNumericProperties`, `CobolAlphanumericProperties` |
| P6 | **Alphanumeric store.** For any string `s` (ISO-8859-1 characters) and `n` in 1..300, after `store(s)`: `value().length() == n`, `value()` starts with `s.substring(0, min(n, s.length()))`, and the rest is spaces. | `CobolAlphanumericProperties` |
| P7 | **NameMapper.** For any set of valid COBOL names (generated to collide: shared hyphen-free spellings, doubled hyphens, leading digits, Java keywords, `RUN`, `MAIN`, `TO-STRING`, `STRING`) split into data names and paragraph names, plus a PROGRAM-ID: every result is a Java_Identifier (`SourceVersion.isIdentifier` and not `SourceVersion.isKeyword(name, RELEASE_21)`, and not in the reserved set), distinct COBOL names map to distinct identifiers, and mapping the same input twice gives the same map. | `NameMapperProperties` |
| P8 | **Translator compiles.** For any valid AST from `ProgramArbitraries.arbitraryProgram()`, `JavaEmitter` output compiles with `JavaCompilation` with no errors. The AST is also printed with `CobolPrinter` and run through `Seance.translate`, which must succeed and compile, so the facade path is covered too. | `SeanceProperties` |
| P9 | **Determinism.** For any valid AST, `Seance.translate(print(ast))` called twice returns equal `TranslationResult`s with identical `javaSource`, and `JavaEmitter` on two structurally equal copies of the AST built separately gives identical text. Cross-JVM determinism is covered by the golden-file test (below). | `SeanceProperties` |
| P10 | **Operand roles.** For any generated values `a`, `b` (with `b ≠ 0` and `a ≠ 0` for the divisor role), PICs wide enough to make roles visible, and a ROUNDED flag, one generated COBOL program applies each of the 9 ADD / SUBTRACT / MULTIPLY / DIVIDE forms (plus `ADD a b TO c d` and `SUBTRACT a b FROM c`) to fresh copies of the operands and DISPLAYs every receiving field. Translated, compiled, and run in the Run_Harness, each output line equals the oracle: the formula from `cobol-semantics.md` ("Operand roles") computed with `BigDecimal` (division via a 38-digit truncated quotient), stored with `ReferenceStore` (P2), and formatted with a test-side display function. 100 tries, one compile per try. | `JavaEmitterProperties` |
| P11 | **ACCEPT round trip.** For any PIC and `x` that fits it, `acceptInto` on the line `x.toPlainString()` (with `\n` or `\r\n`, and random surrounding spaces) stores `x`; for any ISO-8859-1 string without line breaks, `acceptInto(CobolAlphanumeric)` stores what `store` would. | `CobolIOProperties` |
| P12 | **Division precision.** For any `a` and non-zero `b`, `CobolMath.divide(a, b)` equals the quotient computed by test-side long division of the decimal strings, truncated to 38 significant digits. | `CobolMathProperties` |
| P13 | **Alphanumeric compare.** For any strings `a`, `b`, `signum(compare(a, b)) == signum(pad(a, L).compareTo(pad(b, L)))` with `L = max(len)`, and `compare(a, b) == 0` exactly when `a` and `b` differ only by trailing spaces. | `CobolAlphanumericProperties` |

P1–P6 and P10 are the properties the user asked for; P11–P13 give `CobolIO`, `CobolMath`, and comparison their own properties, as `tech.md` requires for every runtime class.

## Testing strategy

**Unit tests** (`<ClassName>Test`, JUnit 5 + AssertJ):

- `CobolNumericTest`: every Verified_Table row that concerns storing or DISPLAY, as `@ParameterizedTest` rows with the exact GnuCOBOL output; constructor validation; `digits()`; `compareTo` across scales.
- `CobolAlphanumericTest`, `CobolIOTest` (with `bind` and byte streams: CRLF, EOF, invalid text, NO ADVANCING, ISO-8859-1 bytes 0x80–0xFF round trip), `CobolMathTest` (zero divisor, T4 values, `power` cases from N18, `timesCount` from N12).
- `NameMapperTest`: the examples above, each reserved-name rule, suffix order, warnings.
- `JavaEmitterTest`: one test per statement form and condition form, asserting the emitted Java fragment (the tables above are the expected text), plus comment escaping (`\u000a` in a literal and in a comment), string escaping, group-item comments, `procedureStart`, method splitting, `TranslationException` for an oversized statement.
- `JavaCompilationTest`: success, a deliberate compile error with line and column, missing runtime on the classpath, `close()` deletes the directory, a 250-deep expression compiles.
- `SeanceTest`: errors pass through with their positions, the facade boundary wraps an internal error, `nameMap` order, warnings.

**Run_Harness** (`dev.seance.core.translate.RunHarness`, test code): compiles with `JavaCompilation`, loads the output directory and the runtime entry in a fresh `URLClassLoader` whose parent is the platform class loader (so each run has its own `CobolIO` static state), calls `CobolIO.bind` through that loader, invokes `main`, and returns stdout as an ISO-8859-1 string. Calls are wrapped in `assertTimeoutPreemptively(5 s)`. This runs trusted test programs inside the test JVM; production runs belong to the equivalence-checker spec and use child processes.

**Execution tests:**

- `StatementExecutionTest`: small COBOL programs per statement form, translated, run, and compared with hand-checked output from the Verified_Table.
- `ProbeTranslationTest`: every probe whose `.expected` is not `COMPILE ERROR` is translated, run with its `.in`, and its output must equal `.expected` byte for byte; every `COMPILE ERROR` probe must make `Seance.translate` throw (Requirement 20.4). This ties the runtime to GnuCOBOL's recorded output without needing `cobc` at test time.
- `ProbeCobcTest` (`@Tag("cobc")`): runs each probe with the local `cobc` and compares with `.expected`. Where the local 3.2.0 and the Dev_Image's 3.1.2 legitimately differ, `verification/README.md` lists the probe as version-dependent and the test skips it with a message.
- `SampleTranslationTest`: every sample translates, compiles, and runs to completion on a fixed input (one line per ACCEPT, kept as a map from sample name to lines inside the test, so `samples/` keeps its `.cbl` + `.md` layout), producing non-empty output; the test fails if `main` throws or a sample has no input entry. Where `cobc` is available, a `@Tag("cobc")` variant also runs the sample with `cobc` on the same input and asserts identical output, an early version of the equivalence check.
- `GoldenFileTest`: the Java for each sample equals `seance-core/src/test/resources/golden/<name>.java`. This checks determinism across JVMs and makes readability changes visible in review. The golden files are regenerated by running the test with `-Dseance.updateGolden=true`.

**Performance:** `TranslationPerformanceTest` translates `FrontEndPerformanceTest.thousandLineProgram()` with 5 warm-ups and 10 measured runs and asserts the median is under 1 second (Requirement 18).

**Property-test workflow:** when a property finds a counterexample, add it as an `@Example` regression test in the same `*Properties` class, fix the code, and add a line to `KIRO_NOTES.md` under "Property-based testing: bugs caught" (`tech.md`).

## Error handling summary

| Situation | Result |
|---|---|
| Malformed source, unsupported construct, semantic error | `ParseException` / `UnsupportedFeatureException` from `FrontEnd` or `Validator`, unchanged |
| VALUE that cobc rejects (per N14–N17) | `ParseException` from `Validator` at the VALUE clause |
| Statement too large for one method | `TranslationException` at the statement |
| Internal error in `NameMapper` or `JavaEmitter` | `TranslationException` at the current statement, with the cause |
| javac error on generated code | `CompilationResult(success = false, diagnostics)`; P8 makes this a test failure, never an expected outcome |
| No system compiler | `IllegalStateException` from `JavaCompilation` |
| Division by zero at run time | `SizeError` caught at the statement; field unchanged |
| STOP RUN / GOBACK at run time | `StopRun` caught in `main`; exit status 0 |
