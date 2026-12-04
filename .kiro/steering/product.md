---
inclusion: always
---

# Product: Séance

> Talk to your dead code.

## What it is
Séance resurrects legacy COBOL. It translates COBOL programs into modern, readable Java 21, explains them in plain English, and **proves** the translation is behaviourally equivalent by running the original (via GnuCOBOL) and the generated Java on the same generated inputs and comparing their output.

Built solo for the Kiroween hackathon, **Resurrection** category.

## Who it's for
- **Hackathon judges**: must understand the value within 30 seconds of opening the app.
- **Developers and modernization teams** who inherit COBOL they cannot read and need a trustworthy path to Java.

## Core user flow
1. User pastes COBOL or picks a bundled sample.
2. **Summon**: Séance parses and translates, showing COBOL and Java side by side.
3. **Explanation panel**: plain-English summary of the program, an explanation per paragraph, and suggested readable names.
4. **Verify**: runs the original via GnuCOBOL and the Java via the JVM on N generated inputs; shows pass/fail per run and, on failure, the input plus expected vs. actual output.

## Features by priority
- **Must**: parser for the supported subset (see `cobol-semantics.md`), deterministic translator, equivalence verifier, web UI, Docker deployment.
- **Should**: AI explanations and readable name suggestions.
- **Could**: paragraph / PERFORM flow diagram; MCP server wrapping `cobc`.

Do not start a Could item until every Must and Should item works on the live URL.

## Principles
1. **Correctness over coverage.** An unsupported construct produces a clear error naming the construct and its line number. Never guess, never silently skip code.
2. **Translation is deterministic code, never LLM output.** The LLM is used only for explanations and name suggestions, and the UI labels them as AI-generated.
3. **GnuCOBOL is the ground truth.** If the Java and GnuCOBOL outputs disagree, the Java is wrong.
4. **The demo must never break.** Bundled samples always work. If the LLM fails, show cached or "explanation unavailable" text; translation and verification still work.
5. **Generated Java reads like a human wrote it.** Paragraphs become methods, names are meaningful, and comments point back to the original COBOL line numbers.

## Non-goals (v1)
File I/O, databases, CICS, JCL, copybooks, REDEFINES, OCCURS, GO TO, EVALUATE, multi-program compilation, EBCDIC, and COMP/COMP-3/BINARY storage. Do not add these even if a task seems to need them; stop and raise it instead.

## UI tone
Dark, séance-inspired theme with playful copy ("Summon" for translate, "Verify" with candle or spirit accents) is welcome, but every action must be obvious to a first-time user and error messages must be plain and specific.

## Success criteria
- Every bundled sample parses, translates, compiles, and passes verification with at least 100 generated inputs.
- On the live URL: page loads in under 3 s, translate in under 2 s, verify in under 30 s for bundled samples.
- A fresh clone runs with only the README instructions (`docker build` + `docker run`).
