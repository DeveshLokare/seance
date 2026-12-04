package dev.seance.core.translate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SequencedMap;
import java.util.Set;

/**
 * The Java names chosen for one program: the class, one field per elementary data item, one method per
 * paragraph, and the helper and local names the emitter asks for later. Every name is unique in the
 * member namespace, so generated code never has a clash.
 */
public final class JavaNames {

    /** Always taken: the generated members and the methods of {@code java.lang.Object}. */
    static final Set<String> RESERVED_MEMBERS = Set.of(
            "main", "run", "procedureStart",
            "equals", "hashCode", "toString", "getClass", "notify", "notifyAll", "wait", "clone", "finalize");

    private final String className;
    private final Map<String, String> fields;
    private final Map<String, String> methods;
    private final SequencedMap<String, String> nameMap;
    private final List<String> warnings;
    private final Set<String> taken;
    private final LocalScope locals;

    JavaNames(String className, Map<String, String> fields, Map<String, String> methods,
            SequencedMap<String, String> nameMap, List<String> warnings, Set<String> taken) {
        this.className = className;
        this.fields = Map.copyOf(fields);
        this.methods = Map.copyOf(methods);
        this.nameMap = nameMap;
        this.warnings = List.copyOf(warnings);
        this.taken = new HashSet<>(taken);
        this.locals = new LocalScope(this.taken);
    }

    public String className() {
        return className;
    }

    /** The field of an elementary data item (COBOL name in upper case). */
    public String field(String cobolName) {
        String name = fields.get(cobolName);
        if (name == null) {
            throw new IllegalArgumentException("no field for data item " + cobolName);
        }
        return name;
    }

    public String method(String paragraphName) {
        String name = methods.get(paragraphName);
        if (name == null) {
            throw new IllegalArgumentException("no method for paragraph " + paragraphName);
        }
        return name;
    }

    public String procedureStartMethod() {
        return "procedureStart";
    }

    /** COBOL name to Java name: elementary items in declaration order, then paragraphs. */
    public SequencedMap<String, String> nameMap() {
        return Collections.unmodifiableSequencedMap(new LinkedHashMap<>(nameMap));
    }

    public List<String> warnings() {
        return warnings;
    }

    /** A new method name not used by any field, method or earlier helper. */
    public String freshMethod(String base) {
        return NameMapper.firstFree(base, taken);
    }

    /** Names for loop counters and temporaries. */
    public LocalScope locals() {
        return locals;
    }

    /**
     * Hands out local variable names that differ from every field and method name and from the names of
     * the enclosing loops, so a loop variable never shadows a field or an outer loop variable.
     */
    public static final class LocalScope {

        private static final String[] LETTERS = {"i", "j", "k", "m", "n"};

        private final Set<String> taken;
        private final List<String> active = new ArrayList<>();
        private final Map<String, Integer> used = new HashMap<>();

        LocalScope(Set<String> taken) {
            this.taken = taken;
        }

        /** A counter name; call {@link #release(String)} when its loop ends. */
        public String counter() {
            for (int round = 0;; round++) {
                for (String letter : LETTERS) {
                    String candidate = round == 0 ? letter : letter + (round + 1);
                    if (free(candidate) && free(candidate + "Max")) {
                        active.add(candidate);
                        active.add(candidate + "Max");
                        return candidate;
                    }
                }
            }
        }

        /** The name of the limit variable that belongs to a counter. */
        public String limit(String counter) {
            return counter + "Max";
        }

        public void release(String counter) {
            active.remove(counter);
            active.remove(counter + "Max");
        }

        /** A temporary name such as {@code sum}, {@code sum2}; released with {@link #release(String)}. */
        public String temporary(String base) {
            int n = used.merge(base, 1, Integer::sum);
            for (int k = n;; k++) {
                String candidate = k == 1 ? base : base + k;
                if (free(candidate)) {
                    active.add(candidate);
                    return candidate;
                }
            }
        }

        private boolean free(String candidate) {
            return !taken.contains(candidate) && !active.contains(candidate)
                    && !JavaNames.RESERVED_LOCALS.contains(candidate);
        }
    }

    /** Names the emitter itself writes in method bodies. */
    static final Set<String> RESERVED_LOCALS = Set.of("args", "stop", "ignored");
}
