package dev.seance.core.verify;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Single-site mutation of generated Java: every mutant changes exactly one site. Comment lines and text inside
 * string literals are never mutated. Used by the mutation properties and by "Haunt the Java", which verifies one
 * mutant of the server's own translation ({@link Verifier#verifyMutant}); it never handles Java from a client.
 */
public final class JavaMutator {

    /** The kinds of mutation. */
    public enum Operator {
        /** {@code .add(} to {@code .subtract(}, {@code .subtract(} to {@code .add(}, {@code .multiply(} to {@code .add(}. */
        ARITHMETIC,
        /** The last digit of a {@code CobolMath.decimal("...")} literal. */
        DECIMAL_LITERAL,
        /** A comparison with zero ({@code > < >= <= == !=}) replaced by its negation. */
        COMPARISON
    }

    /** One mutant: the operator, its 0-based site number, the 1-based source line, and the mutated source. */
    public record Mutant(Operator operator, int site, int line, String description, String source) {
    }

    private static final Pattern ARITHMETIC = Pattern.compile("\\.(add|subtract|multiply)\\(");
    private static final Pattern DECIMAL = Pattern.compile("CobolMath\\.decimal\\(\"([0-9.+-]*)\"\\)");
    private static final Pattern COMPARISON = Pattern.compile("\\) (>=|<=|==|!=|>|<) 0\\)");

    private JavaMutator() {
    }

    /** Every mutant of {@code javaSource}: the ARITHMETIC ones, then DECIMAL_LITERAL, then COMPARISON. */
    public static List<Mutant> all(String javaSource) {
        List<Mutant> all = new ArrayList<>();
        for (Operator operator : List.of(Operator.ARITHMETIC, Operator.DECIMAL_LITERAL, Operator.COMPARISON)) {
            all.addAll(mutants(javaSource, operator));
        }
        return List.copyOf(all);
    }

    /** The mutants of one operator, in source order; {@code site} counts from 0 within the operator. */
    public static List<Mutant> mutants(String javaSource, Operator operator) {
        List<Mutant> mutants = new ArrayList<>();
        String[] lines = javaSource.split("\n", -1);
        int offset = 0;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (!line.trim().startsWith("//")) {
                Matcher m = pattern(operator).matcher(line);
                while (m.find()) {
                    if (insideString(line, m.start())) {
                        continue;
                    }
                    String replacement = replacement(operator, m);
                    if (replacement == null) {
                        continue;
                    }
                    int from = m.start(group(operator));
                    int to = m.end(group(operator));
                    String mutated = javaSource.substring(0, offset + from) + replacement
                            + javaSource.substring(offset + to);
                    mutants.add(new Mutant(operator, mutants.size(), i + 1,
                            line.trim() + "  =>  " + replacement, mutated));
                }
            }
            offset += line.length() + 1;
        }
        return mutants;
    }

    private static Pattern pattern(Operator operator) {
        return switch (operator) {
            case ARITHMETIC -> ARITHMETIC;
            case DECIMAL_LITERAL -> DECIMAL;
            case COMPARISON -> COMPARISON;
        };
    }

    /** The regex group that holds the text to replace. */
    private static int group(Operator operator) {
        return 1;
    }

    private static String replacement(Operator operator, Matcher m) {
        return switch (operator) {
            case ARITHMETIC -> m.group(1).equals("add") ? "subtract" : "add";
            case DECIMAL_LITERAL -> {
                String literal = m.group(1);
                if (literal.isEmpty() || !Character.isDigit(literal.charAt(literal.length() - 1))) {
                    yield null;
                }
                char last = literal.charAt(literal.length() - 1);
                yield literal.substring(0, literal.length() - 1) + (char) ('0' + (last - '0' + 1) % 10);
            }
            case COMPARISON -> switch (m.group(1)) {
                case ">" -> "<=";
                case "<" -> ">=";
                case ">=" -> "<";
                case "<=" -> ">";
                case "==" -> "!=";
                default -> "==";
            };
        };
    }

    /** True when {@code position} lies inside a string literal of the line (an odd number of unescaped quotes). */
    private static boolean insideString(String line, int position) {
        boolean inside = false;
        for (int i = 0; i < position; i++) {
            char c = line.charAt(i);
            if (c == '\\' && inside) {
                i++;
            } else if (c == '"') {
                inside = !inside;
            }
        }
        return inside;
    }
}