package dev.seance.core.gen;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;

import dev.seance.core.print.CobolPrinter;

/** Arbitrary source text (Property 3) and cosmetic mutators of printed programs (Properties 4, 5, 7). */
public final class TextArbitraries {

    public static final int MAX_SOURCE_BYTES = 50 * 1024;

    private TextArbitraries() {
    }

    /** Random text, mutated printed programs, and truncated printed programs. */
    public static Arbitrary<String> arbitraryText() {
        return Arbitraries.randomValue(r -> switch (r.nextInt(5)) {
            case 0 -> randomText(r);
            case 1 -> fixedFormatNoise(r);
            case 2, 3 -> mutate(printed(r), r);
            default -> truncate(printed(r), r);
        });
    }

    private static String printed(Random r) {
        return new CobolPrinter().print(ProgramArbitraries.program(r.nextLong()));
    }

    /** Uniformly random characters (ASCII, controls, a little Unicode), occasionally up to 50 KB. */
    static String randomText(Random r) {
        int length = r.nextInt(10) == 0 ? r.nextInt(MAX_SOURCE_BYTES) : r.nextInt(400);
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            int kind = r.nextInt(20);
            if (kind == 0) {
                sb.append('\n');
            } else if (kind == 1) {
                sb.append((char) r.nextInt(0x20));
            } else if (kind == 2) {
                sb.append((char) (0x80 + r.nextInt(0x2000)));
            } else {
                sb.append((char) (0x20 + r.nextInt(0x5f)));
            }
        }
        return sb.toString();
    }

    /** Lines with a blank indicator and random code-area tokens: reaches the lexer and parser. */
    static String fixedFormatNoise(Random r) {
        String[] words = {"IDENTIFICATION", "DIVISION", ".", "PROGRAM-ID", "X", "DATA", "WORKING-STORAGE", "SECTION",
                "PROCEDURE", "01", "77", "05", "PIC", "9(3)", "X(2)", "VALUE", "'A'", "IF", "ELSE", "END-IF", "PERFORM",
                "UNTIL", "VARYING", "FROM", "BY", "TIMES", "END-PERFORM", "(", ")", "=", ">", "<", "**", "-", "+", "*",
                "/", "AND", "OR", "NOT", "MOVE", "TO", "ADD", "GIVING", "COMPUTE", "DISPLAY", "ACCEPT", "STOP", "RUN",
                "ZERO", "SPACES", "IS", "POSITIVE", "3", "-1.5", "ROUNDED", "EVALUATE", "COPY", "A-B", "P1"};
        StringBuilder sb = new StringBuilder();
        int lines = 1 + r.nextInt(80);
        for (int i = 0; i < lines; i++) {
            StringBuilder line = new StringBuilder("       ");
            int n = r.nextInt(8);
            for (int k = 0; k < n && line.length() < 70; k++) {
                line.append(words[r.nextInt(words.length)]).append(r.nextInt(4) == 0 ? "" : " ");
            }
            sb.append(line).append('\n');
        }
        return sb.toString();
    }

    /** One to five single-character edits, including tabs, stray indicators and quotes. */
    static String mutate(String text, Random r) {
        StringBuilder sb = new StringBuilder(text);
        int edits = 1 + r.nextInt(5);
        char[] interesting = {'\t', '*', '-', '\'', '"', '.', '(', ')', 'X', '9', ' ', '\n', '\r', '$', '@', '0'};
        for (int i = 0; i < edits && !sb.isEmpty(); i++) {
            int at = r.nextInt(sb.length());
            char c = r.nextBoolean() ? interesting[r.nextInt(interesting.length)] : (char) (0x20 + r.nextInt(0x5f));
            switch (r.nextInt(4)) {
                case 0 -> sb.insert(at, c);
                case 1 -> sb.deleteCharAt(at);
                case 2 -> sb.setCharAt(at, c);
                default -> sb.insert(at, "9".repeat(19 + r.nextInt(5))); // oversized literal
            }
        }
        return sb.toString();
    }

    static String truncate(String text, Random r) {
        return text.substring(0, r.nextInt(text.length() + 1));
    }

    // ------------------------------------------------------------ cosmetic mutators

    /** Inserts '*' comment lines at random positions. */
    public static String insertComments(String text, Random r) {
        List<String> lines = new ArrayList<>(text.lines().toList());
        int count = 1 + r.nextInt(6);
        for (int i = 0; i < count; i++) {
            String comment = "      *" + printable(r, r.nextInt(80));
            lines.add(r.nextInt(lines.size() + 1), comment);
        }
        return String.join("\n", lines) + "\n";
    }

    /** Overwrites columns 1-6 and appends text after column 72 on random lines. */
    public static String noiseOutsideCodeArea(String text, Random r) {
        List<String> out = new ArrayList<>();
        for (String line : text.lines().toList()) {
            String l = line;
            if (r.nextBoolean()) {
                l = printable(r, 6) + l.substring(6);
            }
            if (r.nextBoolean()) {
                l = l + " ".repeat(Math.max(0, 72 - l.length())) + printable(r, 1 + r.nextInt(20));
            }
            out.add(l);
        }
        return String.join("\n", out) + "\n";
    }

    /** Randomly re-cases letters outside alphanumeric literals (the printer only uses ' delimiters). */
    public static String recase(String text, Random r) {
        StringBuilder sb = new StringBuilder();
        for (String line : text.lines().toList()) {
            boolean inLiteral = false;
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                if (c == '\'') {
                    inLiteral = !inLiteral;
                    sb.append(c);
                } else if (!inLiteral && Character.isLetter(c) && r.nextBoolean()) {
                    sb.append(Character.isUpperCase(c) ? Character.toLowerCase(c) : Character.toUpperCase(c));
                } else {
                    sb.append(c);
                }
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    /** Printable ASCII without tabs or line breaks. */
    private static String printable(Random r, int length) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < length; i++) {
            sb.append((char) (0x20 + r.nextInt(0x5f)));
        }
        return sb.toString();
    }
}
