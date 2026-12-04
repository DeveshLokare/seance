package dev.seance.core.semantic;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import dev.seance.core.ParseException;
import dev.seance.core.ast.DataItem;
import dev.seance.core.ast.Paragraph;
import dev.seance.core.ast.Program;

/**
 * Indexes every data item (at any nesting depth) and every paragraph of a program by upper-case name
 * (Req 17.1). Names are unique across both kinds; a duplicate is reported at its second declaration
 * (Req 17.3).
 */
public final class SymbolTable {

    private final Map<String, DataItem> dataItems = new HashMap<>();
    private final Map<String, Paragraph> paragraphs = new HashMap<>();

    public SymbolTable(Program program) {
        for (DataItem item : program.workingStorage()) {
            addData(item);
        }
        for (Paragraph p : program.paragraphs()) {
            String name = p.name();
            if (paragraphs.containsKey(name)) {
                throw new ParseException("Duplicate paragraph name " + name + " (first declared at line "
                        + paragraphs.get(name).line() + ")", line(p.line()), column(p.column()));
            }
            if (dataItems.containsKey(name)) {
                throw new ParseException("Paragraph name " + name + " is already the name of a data item (line "
                        + dataItems.get(name).line() + ")", line(p.line()), column(p.column()));
            }
            paragraphs.put(name, p);
        }
    }

    private void addData(DataItem item) {
        DataItem previous = dataItems.putIfAbsent(item.name(), item);
        if (previous != null) {
            throw new ParseException("Duplicate data name " + item.name() + " (first declared at line "
                    + previous.line() + ")", line(item.line()), column(item.column()));
        }
        for (DataItem child : item.children()) {
            addData(child);
        }
    }

    public Optional<DataItem> dataItem(String name) {
        return Optional.ofNullable(dataItems.get(name));
    }

    public Optional<Paragraph> paragraph(String name) {
        return Optional.ofNullable(paragraphs.get(name));
    }

    public boolean isParagraph(String name) {
        return paragraphs.containsKey(name);
    }

    static int line(int line) {
        return Math.max(1, line);
    }

    static int column(int column) {
        return Math.max(1, column);
    }
}
