# Requirements Document

## Introduction

This spec covers the Séance equivalence checker: the `seance-core` package `dev.seance.core.verify` and a batch harness in `seance-runtime`. Given COBOL source, the checker translates the source with `Seance.translate`, compiles the COBOL once with GnuCOBOL and the generated Java once with `JavaCompilation`, runs both on the same generated inputs in child processes, compares their outputs, and returns a report with a verdict. It also adds a script that runs the full build inside the Docker dev image, so every `@Tag("cobc")` test runs on Linux.

The parts, built in this order:

1. **Cobc_Runner**: detects `cobc`, compiles once per verification, runs the binary once per input.
2. **Batch_Harness** (in `seance-runtime`): one child JVM runs many inputs in sequence, each in a fresh class loader.
3. **Java_Runner**: compiles once, drives Batch_Harness children, handles timeouts and restarts.
4. **Input_Generator**: seeded, reproducible stdin lines derived from the ACCEPT targets.
5. **Equivalence_Checker** and **Verification_Report**: per-run comparison and the overall verdict.
6. **Verifier** facade `Seance.verify` with options and the concurrency limit.
7. **Shrinker**: reduces the first failing input.
8. **Docker_Test_Runner**: `scripts/test-in-docker.sh` and `scripts/test-in-docker.ps1`.

The steering documents in `.kiro/steering/` (`product.md`, `tech.md`, `structure.md`, `cobol-semantics.md`) are binding. Every safety limit in this document is the value from the "Executing untrusted code" section of `tech.md`: a 5 s wall-clock timeout per child process run, stdout and stderr each capped at 64 KB, Java children started with `-Xmx64m`, a fresh temporary working directory deleted afterwards, arguments passed to `ProcessBuilder` as a list, source larger than 50 KB rejected, and at most 2 concurrent verifications. The location of the runtime jar follows `structure.md` ("Locating the runtime jar"). The maximum of 200 runs comes from the HTTP API in `structure.md`, and the 30 s verification target comes from the success criteria in `product.md`. Where this document and `cobol-semantics.md` disagree, `cobol-semantics.md` wins, and GnuCOBOL wins over both.

This spec reuses `Seance.translate`, `JavaCompilation`, the runtime classes (`CobolNumeric`, `CobolAlphanumeric`, `CobolIO`, `CobolMath`, `StopRun`, `SizeError`), the AST generators in `seance-core/src/test/java/dev/seance/core/gen/`, the Probes in `verification/`, and `scripts/cobc-run.*`. It changes the parser and the translator only to fix bugs that this spec uncovers (Requirement 1). It changes the test-only Program_Generators as described in Requirement 25.

### Settled behaviour from the Verified_Table

- **Division by zero** outside a condition is verified (row T5: the receiving field is left unchanged, execution continues, exit status 0) and reproduced by the Runtime (`SizeError`, java-translator Requirement 10.8). Division inside a condition is rejected by the Validator unless the divisor is a single non-zero literal (rows N20 to N20d). `cobol-semantics.md` nevertheless says that the Input_Generator should still avoid zero divisors, because the size-error state is not otherwise observable. This spec follows that rule: the Input_Generator gives no zero value to a Divisor_Target (Requirement 12), except a Divisor_Target that is a Fraction_Only_Target, which always receives the empty line and so the value zero (Requirement 11, criterion 7). A zero divisor from such a target or from computed values remains possible and is covered by row T5.
- **ACCEPT of an empty line** is verified (row T6: a numeric target becomes zero). A Fraction_Only_Target such as `PIC V9` or `PIC SV9` keeps only `d` characters of the line and has no integer digit, so no non-empty line can be stored exactly; the Input_Generator writes the empty line for every Fraction_Only_Target (Requirement 11).
- **ACCEPT at end of file** is verified (row T6: a numeric target becomes zero, an alphanumeric target becomes spaces) and reproduced by the Runtime (java-translator Requirement 5.9). This spec still takes the safe rule: the Input_Generator always provides at least one line per Schema_Entry, plus extra cycles when an ACCEPT may run more than once (Requirement 11).

### Decisions for review

These points are not fixed by the request or the steering documents. Each is a proposed rule, written into the requirements below, and can be changed during review.

1. **Timeout of a batch child.** `tech.md` says "every child process: 5 s wall-clock timeout". A Batch_Harness child runs many inputs, so its lifetime exceeds 5 s. This spec applies the 5 s limit to every Run (each Run inside a batch child included) and bounds the batch child's lifetime by its Runs (Requirement 8). The same task that builds the Java_Runner adds this clarification to `tech.md` (Requirement 24, criterion 6).
2. **OUTPUT_LIMIT outcome kind.** A program that prints endlessly is stopped when its stdout reaches the 64 KB cap instead of waiting for the timeout. This needs a fourth Outcome_Kind, `OUTPUT_LIMIT`, in addition to `COMPLETED`, `TIMEOUT` and `CRASHED` (Requirement 2, criterion 5, and Requirement 14).
3. **Timeout early stop.** Without a bound, a program that loops on every input would hold a verification permit for about 100 × 5 s per side. The Equivalence_Checker stops after 3 Runs with a timeout and reports the Runs executed (Requirement 16).
4. **GnuCOBOL rejects a program that Séance accepted.** This is reported as verdict FAILED with the cobc diagnostics, since GnuCOBOL is the ground truth (Requirement 4, criterion 4).
5. **BUSY does not wait.** When both permits are taken, the Verifier returns BUSY at once (Requirement 20).
6. **Generator defaults.** The default Loop_Budget is 10 extra Input_Schema cycles (Requirement 11), and a line takes a boundary value with probability 1/2 (Requirement 12).
7. **The 50 KB source limit** is enforced by `Seance.verify` itself, because verification runs untrusted code (Requirement 19, criterion 6).

### Decided during design review

These points came up in the design review and are now settled; the requirements below reflect them.

1. **Fraction-only ACCEPT targets** (`PIC V9(d)`, `PIC SV9(d)`) receive the empty line, stored as zero (row T6), including when the target is a Divisor_Target (row T5). The Program_Generators rarely choose such a PIC for an ACCEPT target (Requirements 11, 12 and 25).
2. **No batch wrappers for Cobc.** Only `cobc` and `cobc.exe` are executed, always without a shell; a `cobc.bat` or `cobc.cmd` found on the `PATH` makes Cobc unavailable. Requirement 2, criterion 1 has no exception (Requirement 3).
3. **Two test tiers.** The Default_Tier keeps the `@Tag("cobc")` suite at about 5 minutes in Docker with reduced try counts for expensive properties; the Thorough_Tier runs 100 tries for every property and is run once by the final task (Requirements 22, 23, 24 and 26).

### Out of scope

- The web application, the HTTP API (`POST /api/verify` and the others), and their DTOs.
- The production `Dockerfile` and deployment.
- LLM explanations and name suggestions.
- Extending the Supported_Subset, and any change to the parser or translator other than the bug fixes allowed by Requirement 1.
- Equivalence of stderr output and of process exit status beyond the Outcome_Kind.

## Glossary

- **Supported_Subset**, **Unsupported_Construct**, **SeanceException**, **ParseException**, **UnsupportedFeatureException**, **AST**, **Front_End**, **Validator**, **Cobol_Printer**, **Typed_Pic**, **Original_Line_Number**, **Elementary_Item**, **Sample_Program**, **Sample_Suite**, **Cobc**, **Repository**: as defined in the `cobol-parser` requirements.
- **TranslationException**, **Translator**, **Translation_Result**, **Generated_Program**, **Java_Compilation**, **Runtime**, **Numeric_Field**, **Alphanumeric_Field**, **Store_Rules**, **Probe**, **Verified_Table**, **Dev_Image**, **Cobc_Run_Script**, **Run_Harness**: as defined in the `java-translator` requirements.
- **Verifier**: The facade method `Seance.verify` in `dev.seance.core`, which runs the Translator and the Equivalence_Checker under the Concurrency_Limit.
- **Verify_Options**: The record passed to the Verifier holding the requested number of Runs, an optional Seed, and the Per_Run_Timeout.
- **Seed**: The `long` value from which the Input_Generator derives every Test_Input of one verification.
- **Cobc_Runner**: The component in `dev.seance.core.verify` that detects Cobc, compiles COBOL source with Cobc, and runs the compiled binary.
- **Cobc_Executable**: The binary produced by `cobc -x` (`prog` on Linux, `prog.exe` on Windows).
- **Cobc_Version**: The first line of the output of `cobc --version` (for example `cobc (GnuCOBOL) 3.2.0`).
- **Java_Runner**: The component in `dev.seance.core.verify` that compiles a Generated_Program with the Java_Compilation and runs the result through Batch_Harness children.
- **Batch_Harness**: The class in `seance-runtime` that is the `main` class of a Batch_Child; it receives Test_Inputs over its stdin, runs the Generated_Program once per Test_Input, and sends one Run result per Test_Input over its stdout.
- **Batch_Child**: A child JVM process that runs the Batch_Harness.
- **Harness_Protocol**: The framing of messages between the Java_Runner and a Batch_Child, consisting of Input_Frames sent to the Batch_Child and Ready_Frames and Result_Frames sent back.
- **Input_Frame**: A Harness_Protocol message carrying one Test_Input.
- **Result_Frame**: A Harness_Protocol message carrying the Outcome_Kind and the captured stdout bytes of one Run.
- **Ready_Frame**: A Harness_Protocol message that a Batch_Child sends once after start-up, before reading the first Input_Frame.
- **Runtime_Entry**: The classpath entry (jar or classes directory) of `seance-runtime`, located as described in `structure.md`: `SEANCE_RUNTIME_JAR` in production, the code source of `CobolNumeric` in tests.
- **Child_Process**: Any operating-system process started by the Cobc_Runner or the Java_Runner: Cobc compilations, `cobc --version`, Cobc_Executable runs, and Batch_Children.
- **Process_Tree**: A Child_Process together with every descendant process of that Child_Process.
- **Verification_Temp_Dir**: Any temporary directory created during one verification, including Cobc compile directories, per-run working directories, Batch_Child working directories, and the Java_Compilation output directory.
- **Per_Run_Timeout**: The wall-clock limit of one Run, 5 s by default as set in `tech.md`.
- **Compile_Timeout**: The wall-clock limit of each compilation (Cobc, and the in-process Java compile), separate from the Per_Run_Timeout: `SEANCE_COMPILE_TIMEOUT` seconds, 30 by default (changed on 2026-12-04 after a CI flake; compiles used the Per_Run_Timeout before).
- **Output_Cap**: The 64 KB limit from `tech.md` that applies separately to the stdout and to the stderr of every Run and every Child_Process.
- **Input_Schema**: The list of Schema_Entries of a program.
- **Schema_Entry**: One ACCEPT statement of the program with the Typed_Pic of its target, its Original_Line_Number, whether it is a Divisor_Target, and whether it is a Repeatable_Accept.
- **Repeatable_Accept**: An ACCEPT statement that can execute more than once in one program run: an ACCEPT inside an inline PERFORM body, inside a paragraph named by any PERFORM statement (directly or through a chain of PERFORMed paragraphs), or inside a paragraph that is both PERFORMed and reached by fall-through.
- **Divisor_Target**: An ACCEPT target whose data item occurs anywhere in a divisor: the divisor operand of a DIVIDE statement, or the right operand of `/` in an arithmetic expression.
- **Loop_Budget**: The number of extra repetitions of the Input_Schema that the Input_Generator appends when the program has a Repeatable_Accept; configurable, default 10.
- **Input_Generator**: The component in `dev.seance.core.verify` that builds the Input_Schema and produces Test_Inputs from a Seed.
- **Test_Input**: The ordered list of stdin lines for one Run; each line is written followed by a single `\n`.
- **Fraction_Only_Target**: A numeric ACCEPT target whose Typed_Pic has zero integer digits (`i = 0`), such as `PIC V9`, `PIC SV9`, or `PIC V9(3)`.
- **Valid_Input_Line**: A line that suits its Schema_Entry. For a numeric target with integer digits `i` of at least 1, decimal digits `d` and a signed flag: the line matches `[+-]?(\d+(\.\d*)?|\.\d+)`, has at most `i + d` characters, has at most `i` integer digits and at most `d` decimal digits, and starts with `-` or `+` only when the target is signed. For a Fraction_Only_Target: the empty line only, which GnuCOBOL and the Runtime store as zero (Verified_Table row T6). For an alphanumeric target of length `n`: the line has at most `n` characters, each a printable ASCII character (code 0x20 to 0x7E).
- **Run**: One execution of a compiled program, COBOL or Java, on one Test_Input.
- **Run_Outcome**: The Outcome_Kind and the captured stdout bytes of one Run.
- **Outcome_Kind**: One of `COMPLETED` (the program ended normally), `TIMEOUT` (the Run reached the Per_Run_Timeout and was stopped), `CRASHED` (the program ended abnormally), or `OUTPUT_LIMIT` (the Run reached the Output_Cap on stdout and was stopped).
- **Normalized_Output**: Captured stdout bytes in which every `\r\n` pair is replaced by `\n`, with every other byte kept unchanged.
- **Run_Comparison**: The result of comparing the COBOL Run_Outcome and the Java Run_Outcome of one Test_Input: `MATCH`, `MISMATCH`, or `INCONCLUSIVE`.
- **Equivalence_Checker**: The component in `dev.seance.core.verify` that runs the Cobc_Runner and the Java_Runner on the Test_Inputs, produces Run_Comparisons, and builds the Verification_Report.
- **Verification_Report**: The immutable record returned by the Verifier.
- **Verdict**: The overall result in a Verification_Report: `PASSED`, `FAILED`, `INCONCLUSIVE`, `UNAVAILABLE`, or `BUSY`.
- **Failure_Detail**: The part of a Verification_Report describing one MISMATCH: the Test_Input lines, the COBOL Normalized_Output (expected), the Java Normalized_Output (actual), both Outcome_Kinds, and the First_Difference_Line.
- **First_Difference_Line**: The 1-based number of the first line, after splitting both Normalized_Outputs on `\n`, at which the expected and actual output differ; absent when the two Normalized_Outputs are equal.
- **Shrinker**: The component in `dev.seance.core.verify` that searches for a smaller Test_Input that still gives a MISMATCH.
- **Input_Measure**: The size measure the Shrinker defines on Test_Inputs (based on magnitude, number of decimal digits and line length) and uses to decide that one Test_Input is smaller than another.
- **Shrink_Budget**: The 5 s wall-clock limit of one shrinking search.
- **Concurrency_Limit**: The JVM-wide semaphore with 2 permits from `tech.md` that bounds the number of verifications running at the same time.
- **Docker_Test_Runner**: The scripts `scripts/test-in-docker.sh` and `scripts/test-in-docker.ps1`.
- **Fast_Test_Command**: `mvn test -DexcludedGroups=cobc`, as defined in `tech.md`.
- **Program_Generators**: The valid-program AST generators in `seance-core/src/test/java/dev/seance/core/gen/` (including `ProgramArbitraries` and `PicArbitraries`); test code only.
- **Default_Tier**: The test configuration used when no tier is selected, with the try counts that keep the `@Tag("cobc")` tests within the Cobc_Suite_Budget.
- **Thorough_Tier**: The test configuration that runs every jqwik property with 100 tries, selected by the Maven profile `thorough` (`-Pthorough`), by the system property `seance.thorough=true`, or by the thorough flag of the Docker_Test_Runner.
- **Cobc_Suite_Budget**: 5 minutes of wall-clock time for `mvn -q clean verify` run by the Docker_Test_Runner without a CPU limit, with every `@Tag("cobc")` test running.

## Requirements

### Requirement 1: Change policy for the parser and translator

**User Story:** As the maintainer of the completed parser and translator, I want this spec to change them only to fix bugs it uncovers, so that the verified front end and translator stay stable.

#### Acceptance Criteria

1. THE equivalence-checker implementation SHALL reuse `Seance.translate`, `JavaCompilation`, the Runtime classes, the AST generators, the Probes, and the Cobc_Run_Scripts without changing their public behaviour, except for the bug fixes allowed by criterion 2 and the Program_Generators change of Requirement 25.
2. WHEN this spec's tests uncover a bug in the Front_End, the Validator, the Translator, or the Runtime, THE developer SHALL first add a plain `@Example` (or JUnit `@Test`) regression test that reproduces the bug, then fix the bug, and then add a one-line entry to `KIRO_NOTES.md` describing the bug.
3. WHEN a bug fix of criterion 2 is made, THE `cobol-parser` and `java-translator` test suites SHALL keep passing, and THE `CHANGELOG.md` file SHALL record the fix.
4. IF a bug can only be fixed by extending the Supported_Subset or by adding a non-goal from `product.md`, THEN THE developer SHALL stop and raise the bug with the user instead of fixing it.

### Requirement 2: Child process safety

**User Story:** As the operator of the public demo, I want every program run by the verifier confined by the steering limits, so that hostile or looping COBOL never harms the server.

#### Acceptance Criteria

1. THE Cobc_Runner and THE Java_Runner SHALL start every Child_Process with `ProcessBuilder` and an argument list, with every user-derived value passed as one separate list element and with no shell or command interpreter in between.
2. THE Cobc_Runner and THE Java_Runner SHALL give every Child_Process a fresh Verification_Temp_Dir as its working directory.
3. WHEN a Run reaches the Per_Run_Timeout, THE Cobc_Runner or THE Java_Runner that started the Run SHALL stop the Run's Process_Tree with `destroyForcibly()` on every descendant and on the Child_Process, and SHALL record the Outcome_Kind `TIMEOUT`.
4. THE Cobc_Runner and THE Java_Runner SHALL capture at most the Output_Cap of stdout and at most the Output_Cap of stderr from every Run and every Child_Process.
5. WHEN the stdout of a COBOL Run reaches the Output_Cap, THE Cobc_Runner SHALL keep the first 64 KB of stdout, stop the Run's Process_Tree, and record the Outcome_Kind `OUTPUT_LIMIT`; the Batch_Harness applies the same rule to Java Runs (Requirement 6, criterion 6).
6. THE Java_Runner SHALL start every Batch_Child with the JVM option `-Xmx64m`.
7. WHEN the Verifier returns, THE Verifier SHALL have deleted every Verification_Temp_Dir created during that verification, retrying a deletion that fails because Windows still holds a file lock for up to 2 s.
8. WHEN the Verifier returns, by any Verdict or by an exception, THE Process_Tree of every Child_Process started during that verification SHALL have ended.
9. THE Cobc_Runner and THE Java_Runner SHALL read the stdout and stderr of every Child_Process while writing its stdin, so that a Child_Process that writes before reading its input does not block the runner.
10. THE code in `dev.seance.core.verify` SHALL load no Generated_Program class and run no Cobc_Executable inside the JVM that calls the Verifier.

### Requirement 3: Cobc detection and version

**User Story:** As a developer on Linux or Windows, I want the verifier to find GnuCOBOL and report its version, so that I know which compiler produced the expected output.

#### Acceptance Criteria

1. THE Cobc_Runner SHALL look up Cobc on the `PATH` of the running JVM, directory by directory in `PATH` order, taking the first file named `cobc` on Linux, or on Windows the first file named `cobc.exe`, `cobc`, `cobc.bat`, or `cobc.cmd` (checked in that order within each directory).
2. WHEN Cobc is found, THE Cobc_Runner SHALL run `cobc --version` as a Child_Process and SHALL report the Cobc_Version.
3. IF Cobc is not found on the `PATH`, `cobc --version` ends with a non-zero status, or `cobc --version` reaches the Per_Run_Timeout, THEN THE Cobc_Runner SHALL report Cobc as unavailable with a message that states the reason.
4. IF the Cobc_Version does not name a GnuCOBOL 3.x release, THEN THE Cobc_Runner SHALL report Cobc as unavailable with a message naming the Cobc_Version found and stating that GnuCOBOL 3.x is required.
5. THE Cobc_Runner SHALL accept the lookup `PATH` as a constructor parameter, so that tests can simulate a machine without Cobc.
6. THE Cobc_Runner SHALL pass the environment of the running JVM to every Cobc Child_Process, so that the `COB_*` variables required by the Windows MSYS2 build (`MEMORY.md`) reach Cobc.
7. IF the file found by criterion 1 is named `cobc.bat` or `cobc.cmd`, THEN THE Cobc_Runner SHALL report Cobc as unavailable with exactly the message "cobc must be an executable (cobc.exe); batch wrappers are not supported. Use scripts/test-in-docker instead." and SHALL start no Child_Process.
8. THE Cobc_Runner SHALL execute Cobc only as the file named `cobc` or `cobc.exe` found by criterion 1, started directly as Requirement 2, criterion 1 requires.

### Requirement 4: Compiling COBOL once per verification

**User Story:** As the developer of the verifier, I want the COBOL compiled once and reused for every input, so that verification stays within its time budget.

#### Acceptance Criteria

1. WHEN a verification starts and Cobc is available, THE Cobc_Runner SHALL write the COBOL source as UTF-8 into a fresh Verification_Temp_Dir and compile it exactly once with `cobc -x` (default dialect, fixed source format) into a Cobc_Executable in that directory.
2. THE Cobc_Runner SHALL apply the Compile_Timeout and the Output_Cap to the Cobc compilation, stopping its Process_Tree (including compiler subprocesses such as `gcc`) when the timeout is reached.
3. WHEN the Cobc compilation succeeds, THE Cobc_Runner SHALL run the same Cobc_Executable for every Run of that verification.
4. IF Cobc rejects a program that the Translator accepted, THEN THE Equivalence_Checker SHALL return the Verdict `FAILED` with a message stating that GnuCOBOL rejected the program, the first 64 KB of the Cobc diagnostics, and zero Runs executed.
5. IF the Cobc compilation reaches the Compile_Timeout, THEN THE Equivalence_Checker SHALL return the Verdict `INCONCLUSIVE` with a message stating that GnuCOBOL did not finish compiling within the Compile_Timeout.

### Requirement 5: Running the COBOL binary per input

**User Story:** As the developer of the verifier, I want each COBOL run isolated and its outcome classified, so that the expected output is exactly what GnuCOBOL produces.

#### Acceptance Criteria

1. WHEN the Cobc_Runner runs a Test_Input, THE Cobc_Runner SHALL start the Cobc_Executable as a separate Child_Process with a fresh Verification_Temp_Dir as its working directory.
2. THE Cobc_Runner SHALL write every line of the Test_Input followed by `\n` to the Child_Process's stdin and then close stdin.
3. IF the Child_Process exits before reading its whole stdin, THEN THE Cobc_Runner SHALL ignore the resulting write error and continue collecting the Run_Outcome.
4. WHEN the Child_Process exits with status 0 before the Per_Run_Timeout and below the Output_Cap, THE Cobc_Runner SHALL record the Outcome_Kind `COMPLETED`.
5. WHEN the Child_Process exits with a non-zero status or is ended by a signal before the Per_Run_Timeout, THE Cobc_Runner SHALL record the Outcome_Kind `CRASHED`.
6. THE Cobc_Runner SHALL record the captured stdout bytes unchanged in the Run_Outcome.

### Requirement 6: Batch harness

**User Story:** As the developer of the verifier, I want one child JVM to run many inputs with no state shared between them, so that Java runs are fast and still independent.

#### Acceptance Criteria

1. THE Runtime SHALL contain the Batch_Harness, and THE Batch_Harness SHALL use only the Java standard library, so that `seance-runtime` keeps zero dependencies outside test scope.
2. WHEN a Batch_Child starts, THE Batch_Harness SHALL receive the Generated_Program's class directory and class name as command-line arguments and SHALL send one Ready_Frame.
3. WHEN the Batch_Harness reads an Input_Frame, THE Batch_Harness SHALL create a new class loader whose parent is the platform class loader, load the Generated_Program class and every Runtime class through that class loader, bind that loader's `CobolIO` to an in-memory stdin holding the Test_Input lines and an in-memory stdout, and invoke the Generated_Program's `main` method.
4. WHEN the Generated_Program's `main` method returns, THE Batch_Harness SHALL send a Result_Frame with the Outcome_Kind `COMPLETED` and the captured stdout bytes.
5. IF the Generated_Program's `main` method throws any `Throwable`, THEN THE Batch_Harness SHALL send a Result_Frame with the Outcome_Kind `CRASHED`, the stdout bytes captured before the throw, and the throwable's class name.
6. WHEN the in-memory stdout of a Run reaches the Output_Cap, THE Batch_Harness SHALL stop the Run and send a Result_Frame with the Outcome_Kind `OUTPUT_LIMIT` and the first 64 KB of stdout.
7. WHEN a Run ends, THE Batch_Harness SHALL drop every reference to that Run's class loader before reading the next Input_Frame, so that no static state of a Generated_Program or of `CobolIO` carries over to the next Run.
8. WHEN a Run ends with a `VirtualMachineError` (such as `OutOfMemoryError` or `StackOverflowError`), THE Batch_Harness SHALL send the Result_Frame and then exit, so that the Java_Runner starts a new Batch_Child for the remaining Test_Inputs.
9. WHEN the Batch_Harness reads end of file on its stdin, THE Batch_Harness SHALL exit with status 0.
10. THE Batch_Harness SHALL write Harness_Protocol frames only to its own stdout and diagnostics only to its own stderr.

### Requirement 7: Harness protocol framing

**User Story:** As the developer of the verifier, I want inputs and outputs framed so that no program output can be mistaken for a protocol message, so that results are always attributed to the right run.

#### Acceptance Criteria

1. THE Harness_Protocol SHALL frame every Input_Frame and Result_Frame with an explicit byte length, so that any byte sequence (including `\n`, `\r`, zero bytes and text that looks like a frame) can be carried in a frame unchanged.
2. THE Harness_Protocol SHALL provide an encoder that writes Input_Frames, Ready_Frames and Result_Frames to a byte stream, and a decoder that reads them back.
3. FOR ALL Test_Inputs made of ISO-8859-1 lines without `\n`, decoding an encoded Input_Frame SHALL produce a Test_Input equal to the original (round-trip property).
4. FOR ALL Outcome_Kinds and stdout byte arrays up to the Output_Cap, decoding an encoded Result_Frame SHALL produce an equal Outcome_Kind and identical bytes (round-trip property).
5. IF the decoder reads a truncated frame, an unknown frame type, or a length that is negative or larger than the Output_Cap plus the frame header, THEN THE decoder SHALL raise a protocol error, and THE Java_Runner SHALL treat the current Run as `CRASHED` and start a new Batch_Child for the remaining Test_Inputs.

### Requirement 8: Java runner

**User Story:** As the developer of the verifier, I want generated Java compiled once and run in child JVMs that recover from timeouts, so that every input gets a Java result within the limits.

#### Acceptance Criteria

1. WHEN a verification starts, THE Java_Runner SHALL compile the Generated_Program exactly once with the Java_Compilation against the Runtime_Entry.
2. THE Java_Runner SHALL start every Batch_Child with the `java` launcher of the JDK running the Verifier (`java.home`), with `-Xmx64m`, with a classpath containing only the Runtime_Entry, and with the Batch_Harness as the main class.
3. THE Java_Runner SHALL send Test_Inputs to a Batch_Child one Input_Frame at a time, sending the next Input_Frame only after the Result_Frame of the previous Run has arrived.
4. THE Java_Runner SHALL measure the Per_Run_Timeout of a Run from the moment the Input_Frame is sent until its Result_Frame arrives, excluding Batch_Child start-up.
5. WHEN a Run reaches the Per_Run_Timeout, THE Java_Runner SHALL stop the Batch_Child's Process_Tree, record that Run as `TIMEOUT` with empty stdout, and start a new Batch_Child for the remaining Test_Inputs.
6. IF a Batch_Child exits or closes its stdout before sending the Result_Frame of the current Run, THEN THE Java_Runner SHALL record that Run as `CRASHED` and start a new Batch_Child for the remaining Test_Inputs.
7. IF a newly started Batch_Child sends no Ready_Frame within the Per_Run_Timeout, or two Batch_Children in a row end before completing any Run, THEN THE Java_Runner SHALL stop and THE Equivalence_Checker SHALL return the Verdict `UNAVAILABLE` with a message stating that the Java harness could not be started.
8. WHILE a Batch_Child is running, THE Java_Runner SHALL bound the Batch_Child's lifetime by the Per_Run_Timeout of each of its Runs plus the Per_Run_Timeout for start-up, stopping its Process_Tree when that bound is exceeded.
9. WHEN all Test_Inputs have Run_Outcomes, THE Java_Runner SHALL close the Batch_Child's stdin, wait up to the Per_Run_Timeout for the Batch_Child to exit, and then stop its Process_Tree if the Batch_Child is still running.
10. IF the Java_Compilation reports errors for the Generated_Program, THEN THE Equivalence_Checker SHALL return the Verdict `FAILED` with a message stating that the generated Java did not compile and the compiler diagnostics.
11. IF no system Java compiler is available, THEN THE Equivalence_Checker SHALL return the Verdict `UNAVAILABLE` with a message stating that a JDK is required.

### Requirement 9: Locating the runtime

**User Story:** As the operator, I want the verifier to find `seance-runtime` the way the steering describes, so that the same code works in Docker and in tests.

#### Acceptance Criteria

1. THE Verifier SHALL take the Runtime_Entry from the environment variable `SEANCE_RUNTIME_JAR`, as `structure.md` specifies for production.
2. THE Verifier SHALL provide an overload that takes the Runtime_Entry as a `Path`, which tests call with the code source of `CobolNumeric` as `structure.md` specifies.
3. IF `SEANCE_RUNTIME_JAR` is not set, or the Runtime_Entry does not exist, THEN THE Verifier SHALL return the Verdict `UNAVAILABLE` with a message naming `SEANCE_RUNTIME_JAR` and the path checked.

### Requirement 10: Input schema

**User Story:** As the developer of the verifier, I want the inputs derived from the program's ACCEPT statements, so that every generated line is meaningful for the field that reads it.

#### Acceptance Criteria

1. WHEN the Input_Generator receives a validated Program, THE Input_Generator SHALL build an Input_Schema with one Schema_Entry per ACCEPT statement, in source order: leading statements first, then paragraphs in source order, with nested IF and inline PERFORM bodies in place.
2. THE Input_Generator SHALL record on each Schema_Entry the Typed_Pic of the ACCEPT target and the ACCEPT's Original_Line_Number.
3. THE Input_Generator SHALL mark a Schema_Entry as a Repeatable_Accept when its ACCEPT is a Repeatable_Accept.
4. THE Input_Generator SHALL mark a Schema_Entry as a Divisor_Target when its ACCEPT target is a Divisor_Target.
5. WHEN the program contains no ACCEPT statement, THE Input_Generator SHALL produce an empty Input_Schema and empty Test_Inputs.
6. THE Input_Generator SHALL depend only on the Java standard library and `seance-core` classes, with no jqwik dependency in main code.

### Requirement 11: Input lines and loop budget

**User Story:** As the developer of the verifier, I want every program to receive enough valid input lines, so that programs do not run out of input and every line is stored exactly as written.

#### Acceptance Criteria

1. THE Input_Generator SHALL produce, for each Test_Input, one line per Schema_Entry in Input_Schema order.
2. WHERE the Input_Schema contains a Repeatable_Accept, THE Input_Generator SHALL append Loop_Budget further cycles of lines, each cycle producing one new line per Schema_Entry in Input_Schema order.
3. THE Input_Generator SHALL accept the Loop_Budget as a parameter from 0 to 100 and SHALL use 10 when none is given.
4. THE Input_Generator SHALL produce only Valid_Input_Lines for the Schema_Entry each line was generated for, which for a Fraction_Only_Target is the empty line (criterion 7).
5. FOR ALL Schema_Entries with a numeric target and all lines generated for them, storing the line with `CobolIO.acceptInto` SHALL give the target exactly the value written in the line, or zero for the empty line of a Fraction_Only_Target, with no cutting and no truncation (ACCEPT fidelity property).
6. THE Input_Generator SHALL write lines ending in `\n` only, with no `\r`.
7. WHEN the Input_Generator produces a line for a Schema_Entry whose target is a Fraction_Only_Target, THE Input_Generator SHALL write the empty line, which GnuCOBOL and the Runtime store as zero (Verified_Table row T6).

### Requirement 12: Boundary-weighted values and divisors

**User Story:** As a modernization developer, I want inputs that probe the edges of every field, so that rounding, truncation and sign bugs show up in few runs.

#### Acceptance Criteria

1. THE Input_Generator SHALL define, for each numeric Schema_Entry whose target is not a Fraction_Only_Target, a boundary set made of: zero; the largest and the smallest values that a Valid_Input_Line for the target can express; the values one unit of the last decimal place inside each of those; the values one unit of the last decimal place away from zero that the target can hold; values whose last written digit is 5; and, for a signed target whose `i + d` is at least 2, negative values.
2. WHEN the Input_Generator produces a numeric line for a target that is not a Fraction_Only_Target, THE Input_Generator SHALL pick a value from the boundary set of criterion 1 with probability 1/2, and otherwise a value drawn uniformly from all values that a Valid_Input_Line for the target can express.
3. WHEN the Input_Generator produces an alphanumeric line, THE Input_Generator SHALL pick with probability 1/2 one of the empty line, a line of exactly the target length, a line of spaces, and a line with trailing spaces, and otherwise random printable ASCII text of random length up to the target length.
4. WHILE a Schema_Entry is a Divisor_Target whose target is not a Fraction_Only_Target, THE Input_Generator SHALL exclude zero (and every spelling of zero such as `0.0` or `-0`) from the values generated for that Schema_Entry, as `cobol-semantics.md` requires.
5. WHILE a Schema_Entry is a Divisor_Target whose target is a Fraction_Only_Target, THE Input_Generator SHALL write the empty line of Requirement 11, criterion 7, and the resulting zero divisor SHALL follow the verified division-by-zero behaviour of Verified_Table row T5.

### Requirement 13: Seeded reproducibility

**User Story:** As a developer investigating a failure, I want a verification to be reproducible from its seed, so that I can rerun the exact inputs that failed.

#### Acceptance Criteria

1. THE Input_Generator SHALL derive every Test_Input of a verification from the Seed and the Input_Schema alone, using a pseudo-random generator whose algorithm is fixed by the Java SE specification (such as `java.util.SplittableRandom` or `java.util.Random`).
2. FOR ALL programs and Seeds, generating the Test_Inputs twice, in the same JVM or in different JVMs, on Linux or on Windows, SHALL give identical Test_Inputs (determinism property).
3. WHEN Verify_Options gives no Seed, THE Verifier SHALL choose a random Seed and SHALL record the chosen Seed in the Verification_Report.
4. FOR ALL programs and Seeds whose Runs all end `COMPLETED` or `CRASHED` on both sides, verifying twice with the same Seed SHALL give Verification_Reports that are equal when the timing fields are ignored (report determinism property).

### Requirement 14: Run comparison

**User Story:** As a hackathon judge, I want each input judged by clear rules, so that a pass means the Java printed exactly what GnuCOBOL printed.

#### Acceptance Criteria

1. THE Equivalence_Checker SHALL compare the COBOL and Java Run_Outcomes of every Test_Input by Outcome_Kind and by Normalized_Output, byte for byte.
2. THE Equivalence_Checker SHALL apply the same `\r\n` to `\n` replacement to both outputs and SHALL make no other change (no trimming, no case change, no change to a lone `\r`).
3. WHEN both Outcome_Kinds are `COMPLETED`, or both are `CRASHED`, and the two Normalized_Outputs are identical, THE Equivalence_Checker SHALL record the Run_Comparison `MATCH`.
4. WHEN both Outcome_Kinds are `TIMEOUT`, or both are `OUTPUT_LIMIT` with identical Normalized_Outputs, THE Equivalence_Checker SHALL record the Run_Comparison `INCONCLUSIVE`.
5. WHEN the Outcome_Kinds differ, or the Normalized_Outputs differ in any case not covered by criterion 4, THE Equivalence_Checker SHALL record the Run_Comparison `MISMATCH`.
6. WHEN a Run_Comparison is `MISMATCH`, THE Equivalence_Checker SHALL compute the First_Difference_Line, counting a line that exists in one output only as differing.

### Requirement 15: Verdicts

**User Story:** As a hackathon judge, I want one overall verdict per verification, so that I can tell at a glance whether the translation is proven, broken, or unproven.

#### Acceptance Criteria

1. WHEN every executed Run_Comparison is `MATCH` and the requested number of Runs was executed, THE Equivalence_Checker SHALL return the Verdict `PASSED`.
2. WHEN at least one Run_Comparison is `MISMATCH`, THE Equivalence_Checker SHALL return the Verdict `FAILED`.
3. WHEN no Run_Comparison is `MISMATCH` and at least one Run_Comparison is `INCONCLUSIVE` or fewer Runs than requested were executed, THE Equivalence_Checker SHALL return the Verdict `INCONCLUSIVE`.
4. IF Cobc is unavailable for a reason other than Requirement 3, criterion 7, THEN THE Verifier SHALL return the Verdict `UNAVAILABLE` with the message "GnuCOBOL not available" followed by the reason from the Cobc_Runner, and SHALL return without throwing.
5. WHEN the Verifier cannot acquire a Concurrency_Limit permit, THE Verifier SHALL return the Verdict `BUSY` (Requirement 20).
6. IF Cobc is unavailable because of Requirement 3, criterion 7, THEN THE Verifier SHALL return the Verdict `UNAVAILABLE` with exactly the message "cobc must be an executable (cobc.exe); batch wrappers are not supported. Use scripts/test-in-docker instead." and SHALL return without throwing.

### Requirement 16: Bounding the total verification time

**User Story:** As the operator of the public demo, I want a looping program to release its permit quickly, so that one bad program cannot block verification for minutes.

#### Acceptance Criteria

1. WHEN 3 Test_Inputs of one verification have had a Run ending with the Outcome_Kind `TIMEOUT` on the COBOL side or the Java side, THE Equivalence_Checker SHALL start no Run for any further Test_Input on either side and SHALL build the Verification_Report from the Test_Inputs that have both Run_Outcomes.
2. WHEN the Equivalence_Checker stops early by criterion 1, THE Verification_Report SHALL state the number of Runs executed and that verification stopped after 3 timed-out Runs.

### Requirement 17: Verification report

**User Story:** As a developer, I want the report to hold everything needed to understand and reproduce a result, so that I can act on a failure without rerunning blind.

#### Acceptance Criteria

1. THE Verification_Report SHALL hold the Verdict, a human-readable message, the number of Runs requested, executed, matched, mismatched, and inconclusive, the Seed, and the Cobc_Version (absent when Cobc is unavailable).
2. THE Verification_Report SHALL hold timings in milliseconds for the Cobc compilation, the Java compilation, all COBOL Runs, all Java Runs, shrinking, and the whole verification.
3. THE Verification_Report SHALL hold a Failure_Detail for each of the first 5 Runs, in Run order, whose Run_Comparison is `MISMATCH`.
4. THE Failure_Detail SHALL hold the Test_Input lines, the expected (COBOL) Normalized_Output, the actual (Java) Normalized_Output, both Outcome_Kinds, and the First_Difference_Line.
5. WHEN the Verdict is `FAILED` because of a `MISMATCH`, THE Verification_Report SHALL also hold the shrunk Failure_Detail produced by the Shrinker for the first failing Run.
6. THE Verification_Report SHALL be an immutable record containing only values that come from the source, the Seed, the program runs, the Cobc_Version, and the timings.

### Requirement 18: Counterexample shrinking

**User Story:** As a developer, I want the first failing input simplified, so that I can see the smallest case that breaks the translation.

#### Acceptance Criteria

1. WHEN a verification has at least one `MISMATCH`, THE Shrinker SHALL start from the Test_Input of the first `MISMATCH` and greedily try candidate Test_Inputs that are smaller by the Input_Measure: values with smaller magnitude, values with fewer decimal digits, zero, and shorter alphanumeric lines.
2. THE Shrinker SHALL accept a candidate only when running the candidate through the Cobc_Runner and the Java_Runner gives a `MISMATCH`, and SHALL continue from the accepted candidate until no candidate is accepted or the Shrink_Budget is spent.
3. THE Shrinker SHALL generate only Valid_Input_Lines for the Schema_Entry of each line, and SHALL keep zero out of every Divisor_Target line whose target is not a Fraction_Only_Target.
4. WHEN the Shrink_Budget is spent, THE Shrinker SHALL stop and return the smallest accepted Test_Input found so far.
5. FOR ALL shrinking results, the shrunk Test_Input SHALL give a `MISMATCH` and SHALL have an Input_Measure less than or equal to the Input_Measure of the original Test_Input (shrinking property).
6. THE Shrinker SHALL apply every limit of Requirement 2 to the Runs it starts, and those Runs SHALL hold the same Concurrency_Limit permit as the verification.

### Requirement 19: Verifier facade and options

**User Story:** As the developer of the web app, I want one call that verifies COBOL source with sensible defaults, so that the verify endpoint stays thin.

#### Acceptance Criteria

1. THE Verifier SHALL provide `Seance.verify(String cobolSource, VerifyOptions options)` returning a Verification_Report, and `Seance.verify(String cobolSource)` using the default Verify_Options.
2. THE Verify_Options SHALL default to 100 Runs, a random Seed, and the Per_Run_Timeout of 5 s from `tech.md`.
3. IF Verify_Options requests fewer than 1 or more than 200 Runs, THEN THE Verify_Options constructor SHALL throw `IllegalArgumentException` naming the allowed range 1 to 200.
4. IF Verify_Options gives a Per_Run_Timeout that is zero, negative, or longer than the 5 s limit in `tech.md`, THEN THE Verify_Options constructor SHALL throw `IllegalArgumentException` naming the allowed range.
5. WHEN the Verifier receives source, THE Verifier SHALL run the Translator first and SHALL propagate any ParseException, UnsupportedFeatureException, or TranslationException unchanged.
6. IF the source is larger than 50 KB, THEN THE Verifier SHALL throw a ParseException with line 1 and column 1 stating the 50 KB limit, before translating and before starting any Child_Process.
7. THE Verifier SHALL run the Translator, the Cobc availability check, the Concurrency_Limit acquisition, and the Equivalence_Checker in that order.
8. THE code in `dev.seance.core.verify` SHALL use SLF4J for logging and SHALL write nothing to `System.out` or `System.err`.
9. THE Equivalence_Checker SHALL accept the COBOL source and the Java source of the Generated_Program as separate inputs, so that tests can verify a deliberately mutated Generated_Program against the original COBOL.

### Requirement 20: Concurrency limit

**User Story:** As the operator of the public demo, I want at most two verifications at a time with an immediate busy answer, so that the server never queues work without end.

#### Acceptance Criteria

1. THE Verifier SHALL guard the Equivalence_Checker with the Concurrency_Limit, one semaphore with 2 permits shared by every caller in the JVM.
2. IF no permit is free when the Verifier tries to acquire one, THEN THE Verifier SHALL return at once, without waiting, a Verification_Report with the Verdict `BUSY` and the message "Séance is busy verifying other programs; try again in a few seconds".
3. WHEN the Verifier finishes holding a permit, by any Verdict or by an exception, THE Verifier SHALL release the permit.
4. WHILE 2 verifications hold permits, THE Verifier SHALL return `BUSY` to a third concurrent call and SHALL start no Child_Process for that call.

### Requirement 21: Performance

**User Story:** As a hackathon judge, I want verification of a bundled sample to finish within half a minute, so that the Verify button feels responsive.

#### Acceptance Criteria

1. WHEN the Verifier verifies any Sample_Program with 100 Runs inside the Dev_Image limited to 1 CPU (`docker run --cpus 1`), THE Verifier SHALL return within 30 s, measured as the wall-clock time of `Seance.verify` including both compilations and all COBOL and Java Runs.
2. THE test suite SHALL include a test tagged `@Tag("cobc")` and `@Tag("slow")` that verifies every Sample_Program with 100 Runs, records the timings of each Verification_Report, and asserts the bound of criterion 1 when run with the 1-CPU limit.
3. WHEN the performance test has run, THE `KIRO_NOTES.md` file SHALL record the measured timings per Sample_Program.
4. IF the bound of criterion 1 is not met, THEN THE developer SHALL optimize the Cobc_Runner, the Java_Runner, or the Batch_Harness until the bound is met, before starting any later task.

### Requirement 22: Docker test runner

**User Story:** As a developer on Windows, I want to run the whole build on Linux with GnuCOBOL with one command, so that the `cobc` tests and the CR probes skipped on Windows run too.

#### Acceptance Criteria

1. THE Repository SHALL contain `scripts/test-in-docker.sh` and `scripts/test-in-docker.ps1`.
2. WHEN the Docker_Test_Runner runs, THE Docker_Test_Runner SHALL run `mvn -q clean verify` inside a container of an image built from the same base image and GnuCOBOL package as the Dev_Image, with Maven installed.
3. WHEN that image does not exist locally, THE Docker_Test_Runner SHALL build the image before running the tests.
4. THE Docker_Test_Runner SHALL mount the Repository read-only and SHALL build from a copy inside the container, so that the host's `target/` directories are left untouched.
5. THE Docker_Test_Runner SHALL keep the Maven local repository in a named Docker volume, so that later runs reuse downloaded dependencies.
6. THE Docker_Test_Runner SHALL pass every argument to `docker` as a separate argument, with no interpolated shell string built from user input.
7. THE Docker_Test_Runner SHALL accept an optional CPU limit (`--cpus N` in the shell script, `-Cpus N` in PowerShell) and pass the limit to `docker run`.
8. WHEN `mvn -q clean verify` finishes, THE Docker_Test_Runner SHALL exit with the exit status of Maven.
9. WHEN the Docker_Test_Runner runs on Linux, THE `@Tag("cobc")` tests SHALL run without skipping, including the Probes `T9-accept-crlf` and `N19c-accept-truncation` that are skipped on Windows.
10. THE `verification/README.md` or `README.md` file SHALL document the Docker_Test_Runner commands, including the thorough flag of criterion 11.
11. WHERE the thorough flag is given (`--thorough` in the shell script, `-Thorough` in PowerShell), THE Docker_Test_Runner SHALL run the tests in the Thorough_Tier by passing `-Pthorough` to Maven.

### Requirement 23: Correctness properties

**User Story:** As a developer, I want the checker itself tested by properties, so that a PASSED verdict can be trusted.

#### Acceptance Criteria

1. FOR ALL Sample_Programs and all Seeds, THE Verifier SHALL return the Verdict `PASSED` (samples equivalence property, `@Tag("cobc")`).
2. FOR ALL programs from the valid-program AST generators that contain at least one ACCEPT and one DISPLAY, printed with the Cobol_Printer, THE Generated_Program and the Cobc_Executable SHALL give Run_Comparison `MATCH` or `INCONCLUSIVE` on every generated Test_Input (differential property, `@Tag("cobc")` and `@Tag("slow")`, try count per Requirement 26).
3. FOR every Sample_Program and every mutation operator (an arithmetic operator replaced by another, a numeric literal changed, a comparison flipped), at least one mutant of the Generated_Program made by that operator SHALL get the Verdict `FAILED` with 100 Runs, and THE test SHALL report every mutant that gets `PASSED` (mutation property, `@Tag("cobc")`).
4. FOR ALL programs and Seeds, THE Input_Generator SHALL give identical Test_Inputs, and THE Verifier SHALL give Verification_Reports equal apart from timings, as stated in Requirement 13 (determinism property).
5. FOR ALL Input_Schemas and Seeds, every generated line SHALL be a Valid_Input_Line for its Schema_Entry, and no line of a Divisor_Target that is not a Fraction_Only_Target SHALL have the value zero (input validity property).
6. FOR ALL Generated_Programs from the Sample_Suite and the generators and all Test_Inputs, running a Test_Input twice in one Batch_Child SHALL give the same Run_Outcome both times and the same Run_Outcome as running it alone in a separate Batch_Child (harness isolation property).
7. WHEN a program loops forever, THE Cobc_Runner and THE Java_Runner SHALL each record `TIMEOUT` for the Run within the Per_Run_Timeout plus 2 s (safety property, timeout).
8. WHEN a program prints without end, THE Cobc_Runner and THE Java_Runner SHALL each record `OUTPUT_LIMIT` with exactly 64 KB of stdout (safety property, output cap).
9. WHEN any verification returns, no Process_Tree and no Verification_Temp_Dir of that verification SHALL remain (safety property, cleanup).
10. FOR ALL failing verifications produced by mutants, the shrunk Test_Input SHALL still give a `MISMATCH` and SHALL have an Input_Measure no larger than the original (shrinking property).
11. THE test suite SHALL implement each property of this requirement with jqwik in a class named `<ClassName>Properties`, with the try counts of the Default_Tier and the Thorough_Tier defined in Requirement 26, as `tech.md` requires.
12. IF Cobc is not on the `PATH`, THEN every test tagged `@Tag("cobc")` SHALL skip itself through a JUnit assumption.

### Requirement 24: Tests, notes, and documentation

**User Story:** As a developer, I want the verifier covered by tests and its decisions written down, so that regressions are caught and the next person knows how it works.

#### Acceptance Criteria

1. THE test suite SHALL include unit tests named `<ClassName>Test` for the Cobc_Runner, the Batch_Harness, the Harness_Protocol encoder and decoder, the Java_Runner, the Input_Generator, the Equivalence_Checker, the Shrinker, Verify_Options, and the Verifier.
2. THE tests that do not need Cobc SHALL pass with the Fast_Test_Command on a machine without Cobc, including tests of the `UNAVAILABLE` Verdict that simulate a missing Cobc through the lookup `PATH` of Requirement 3, criterion 5.
3. WHEN a task of this spec is completed, THE Fast_Test_Command SHALL pass; WHEN the task touches Cobc, THE Docker_Test_Runner SHALL also pass in the Default_Tier.
4. WHEN a jqwik property finds a counterexample, THE test suite SHALL gain a plain `@Example` regression test reproducing the counterexample before the fix, and `KIRO_NOTES.md` SHALL gain a one-line entry under "Property-based testing: bugs caught".
5. WHEN a task adds a class, script, or folder that `structure.md` does not list, THE same task SHALL add it to `structure.md`.
6. WHEN the Java_Runner is built, THE same task SHALL add to the "Executing untrusted code" section of `tech.md` that the 5 s timeout applies to each Run inside a Batch_Child, and THE task SHALL record the change in `KIRO_NOTES.md` under "Steering".
7. WHEN the final task of this spec is completed, THE `MEMORY.md`, `CHANGELOG.md`, and `KIRO_NOTES.md` files SHALL be updated, with `KIRO_NOTES.md` describing under "Spec-driven development" how this spec was structured, the Batch_Harness design, and what differential testing found.
8. WHEN the final task of this spec is completed, THE Docker_Test_Runner SHALL have been run once in the Thorough_Tier, and THE `KIRO_NOTES.md` file SHALL record the wall-clock duration of that run, the try count of each property, and the results, including every counterexample found.
9. WHEN the steering documents change because of this spec, THE same task SHALL record the change in `KIRO_NOTES.md` under "Steering".

### Requirement 25: Fraction-only ACCEPT targets in the program generators

**User Story:** As a developer, I want the program generators to rarely make an ACCEPT target that can only receive zero, so that differential testing is spent on inputs that exercise the translation.

#### Acceptance Criteria

1. WHEN the Program_Generators choose the target of an ACCEPT statement, THE Program_Generators SHALL choose a Fraction_Only_Target for at most 1 in 100 ACCEPT statements, measured over at least 1000 generated programs.
2. THE Program_Generators SHALL generate fraction-only PICs (`PIC V9(d)`, `PIC SV9(d)`) for at least 1 in 100 numeric data items that are not ACCEPT targets, measured over at least 1000 generated programs, so that DISPLAY, MOVE and arithmetic on such items stay covered.
3. THE test suite SHALL include a `@Tag("cobc")` example test that verifies a program whose ACCEPT targets include a `PIC V9` item and a `PIC SV9` item, one of them used as a divisor, and expects the Verdict `PASSED`.
4. THE change to the Program_Generators SHALL be confined to test code under `seance-core/src/test/`, leaving the Front_End, the Validator, the Translator, and the Runtime as they are.

### Requirement 26: Test tiers

**User Story:** As a developer, I want a fast default test run and a thorough run on demand, so that every task finishes in minutes while the full 100-try check stays available.

#### Acceptance Criteria

1. WHILE no tier is selected, THE test suite SHALL run in the Default_Tier.
2. WHILE the Default_Tier is active, THE differential property (Requirement 23, criterion 2) and THE mutation property (Requirement 23, criterion 3) SHALL each run between 10 and 20 tries.
3. WHILE the Default_Tier is active, every other `@Tag("cobc")` property SHALL run at most 100 tries, with the count of each property stated in the design and chosen so that criterion 5 holds.
4. WHILE the Default_Tier is active, every jqwik property not tagged `@Tag("cobc")` SHALL run 100 tries.
5. WHILE the Default_Tier is active, `mvn -q clean verify` run by the Docker_Test_Runner SHALL finish within the Cobc_Suite_Budget.
6. WHERE the Thorough_Tier is selected, every jqwik property SHALL run 100 tries.
7. THE root `pom.xml` SHALL define a Maven profile `thorough` that selects the Thorough_Tier by setting the system property `seance.thorough=true` for the test runs of every module.
8. WHEN the system property `seance.thorough` has the value `true`, THE test suite SHALL run in the Thorough_Tier.
9. THE `tech.md` steering document SHALL describe both tiers, the Cobc_Suite_Budget, and the commands that select the Thorough_Tier.
