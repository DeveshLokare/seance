package dev.seance.core.translate;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToLongFunction;

import dev.seance.core.ast.Statement;

/**
 * Decides where to cut a statement list that is too large for one JVM method (64 KB of bytecode). Sizes
 * are estimated in characters of generated Java, which is more than the bytecode they produce, and the
 * limit leaves a wide margin.
 */
final class MethodSplitter {

    /** The most generated characters kept in one method. */
    static final long LIMIT = 30_000;

    /** A continuation method: its name and the statements it runs. */
    record Helper(String name, List<Statement> statements) {
    }

    boolean fits(List<Statement> statements, ToLongFunction<Statement> weight) {
        long sum = 0;
        for (Statement s : statements) {
            sum += weight.applyAsLong(s);
            if (sum > LIMIT) {
                return false;
            }
        }
        return true;
    }

    /** Consecutive chunks of at most {@link #LIMIT} each; a lone statement that is bigger forms its own chunk. */
    List<List<Statement>> chunks(List<Statement> statements, ToLongFunction<Statement> weight) {
        List<List<Statement>> chunks = new ArrayList<>();
        List<Statement> current = new ArrayList<>();
        long size = 0;
        for (Statement s : statements) {
            long w = weight.applyAsLong(s);
            if (!current.isEmpty() && size + w > LIMIT) {
                chunks.add(current);
                current = new ArrayList<>();
                size = 0;
            }
            current.add(s);
            size += w;
        }
        if (!current.isEmpty()) {
            chunks.add(current);
        }
        return chunks;
    }
}
