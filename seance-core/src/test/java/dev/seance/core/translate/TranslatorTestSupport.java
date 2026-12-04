package dev.seance.core.translate;

import java.util.ArrayList;
import java.util.List;

import dev.seance.core.Seance;
import dev.seance.core.TranslationResult;

/** Builds small fixed-format COBOL programs for translator tests. */
final class TranslatorTestSupport {

    private TranslatorTestSupport() {
    }

    /** Data used by most tests; the item I exists so a loop counter named i must be avoided. */
    static final List<String> STANDARD_DATA = List.of(
            "01 GRP.",
            "   05 NUM PIC 9(3).",
            "   05 SNUM PIC S9(3).",
            "   05 DEC PIC 9(3)V99.",
            "   05 TXT PIC X(5).",
            "77 CNT PIC 99.",
            "77 ALPHA PIC X(3).",
            "77 I PIC 9.");

    static String source(String programId, List<String> data, String... procedure) {
        List<String> lines = new ArrayList<>(List.of(
                "IDENTIFICATION DIVISION.", "PROGRAM-ID. " + programId + ".", "DATA DIVISION.",
                "WORKING-STORAGE SECTION."));
        lines.addAll(data);
        lines.add("PROCEDURE DIVISION.");
        lines.addAll(List.of(procedure));
        StringBuilder sb = new StringBuilder();
        for (String l : lines) {
            sb.append("       ").append(l).append('\n');
        }
        return sb.toString();
    }

    static String source(List<String> data, String... procedure) {
        return source("DEMO", data, procedure);
    }

    static String source(String... procedure) {
        return source(STANDARD_DATA, procedure);
    }

    static TranslationResult translate(String... procedure) {
        return Seance.translate(source(procedure));
    }

    static String java(String... procedure) {
        return unwrapped(translate(procedure).javaSource());
    }

    static String java(List<String> data, String... procedure) {
        return unwrapped(Seance.translate(source(data, procedure)).javaSource());
    }

    /** Joins lines the writer wrapped at 100 columns, so assertions do not depend on where a break fell. */
    static String unwrapped(String java) {
        return java.replaceAll(",\n {12,}", ", ").replaceAll("\n {12,}\\.", ".");
    }

    /** Runs a program built from the standard data and the given procedure lines. */
    static String run(String stdin, String... procedure) {
        return RunHarness.run(source(procedure), stdin);
    }

    static String run(List<String> data, String stdin, String... procedure) {
        return RunHarness.run(source(data, procedure), stdin);
    }
}
