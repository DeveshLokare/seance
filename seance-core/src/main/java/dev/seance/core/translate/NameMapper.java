package dev.seance.core.translate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SequencedMap;
import java.util.Set;

import javax.lang.model.SourceVersion;

import dev.seance.core.ast.DataItem;
import dev.seance.core.ast.Paragraph;
import dev.seance.core.ast.Program;

/**
 * Maps COBOL names to readable Java identifiers: {@code WS-CUST-BAL} becomes {@code wsCustBal} and
 * {@code SIMPLE-INTEREST} becomes {@code SimpleInterest}. Names are resolved in a fixed order (class,
 * elementary items in declaration order, paragraphs in source order), so the result is deterministic and
 * distinct COBOL names always get distinct Java names.
 */
public final class NameMapper {

    /** Types the generated code refers to by simple name, so the class must not use them. */
    static final Set<String> RESERVED_TYPES = Set.of(
            "String", "Object", "CobolNumeric", "CobolAlphanumeric", "CobolIO", "CobolMath", "StopRun", "SizeError");

    /** Contextual keywords: legal identifiers in most places, but confusing to read. */
    private static final Set<String> CONTEXTUAL = Set.of("var", "yield", "record", "sealed", "permits", "when");

    public JavaNames map(Program program) {
        List<String> warnings = new ArrayList<>();
        Set<String> taken = new HashSet<>(JavaNames.RESERVED_MEMBERS);

        String className = className(program.programId(), warnings);

        Map<String, String> fields = new HashMap<>();
        Map<String, String> methods = new HashMap<>();
        SequencedMap<String, String> nameMap = new LinkedHashMap<>();

        List<DataItem> elementary = new ArrayList<>();
        for (DataItem item : program.workingStorage()) {
            collectElementary(item, elementary);
        }
        for (DataItem item : elementary) {
            String java = member(item.name(), "f", "Data item", taken, warnings);
            fields.put(item.name(), java);
            nameMap.put(item.name(), java);
        }
        for (Paragraph p : program.paragraphs()) {
            String java = member(p.name(), "p", "Paragraph", taken, warnings);
            methods.put(p.name(), java);
            nameMap.put(p.name(), java);
        }
        return new JavaNames(className, fields, methods, nameMap, warnings, taken);
    }

    private static void collectElementary(DataItem item, List<DataItem> out) {
        if (item.isGroup()) {
            for (DataItem child : item.children()) {
                collectElementary(child, out);
            }
        } else {
            out.add(item);
        }
    }

    private static String className(String programId, List<String> warnings) {
        String base = camel(programId, true, "P");
        if (RESERVED_TYPES.contains(base)) {
            String renamed = base + "Program";
            warnings.add("Program " + programId + " is named " + renamed + " in Java (" + base
                    + " is a type the generated code uses)");
            return renamed;
        }
        return base;
    }

    private static String member(String cobolName, String digitPrefix, String kind, Set<String> taken,
            List<String> warnings) {
        String base = camel(cobolName, false, digitPrefix);
        String candidate = base;
        if (isKeyword(candidate)) {
            candidate = candidate + "_";
        }
        String chosen = firstFree(candidate, taken);
        if (!chosen.equals(base)) {
            String why = isKeyword(base) ? base + " is a Java keyword"
                    : JavaNames.RESERVED_MEMBERS.contains(base) ? base + " is reserved" : base + " is already used";
            warnings.add(kind + " " + cobolName + " is named " + chosen + " in Java (" + why + ")");
        }
        return chosen;
    }

    /** The first of {@code name}, {@code name_2}, {@code name_3}, ... that is not taken; marks it taken. */
    static String firstFree(String name, Set<String> taken) {
        String candidate = name;
        for (int k = 2; taken.contains(candidate); k++) {
            candidate = name + "_" + k;
        }
        taken.add(candidate);
        return candidate;
    }

    static boolean isKeyword(String name) {
        return SourceVersion.isKeyword(name, SourceVersion.RELEASE_21) || CONTEXTUAL.contains(name)
                || name.equals("_");
    }

    /**
     * Splits on hyphens, lower-cases each part and capitalizes the first letter of every part after the
     * first (and of the first as well when {@code upperFirst}). A leading digit gets {@code digitPrefix}.
     */
    static String camel(String cobolName, boolean upperFirst, String digitPrefix) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (String raw : cobolName.split("-")) {
            String part = raw.replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
            if (part.isEmpty()) {
                continue;
            }
            if (!first || upperFirst) {
                part = Character.toUpperCase(part.charAt(0)) + part.substring(1);
            }
            sb.append(part);
            first = false;
        }
        if (sb.isEmpty()) {
            sb.append(upperFirst ? "Program" : "x");
        }
        if (Character.isDigit(sb.charAt(0))) {
            sb.insert(0, digitPrefix);
        }
        return sb.toString();
    }
}
