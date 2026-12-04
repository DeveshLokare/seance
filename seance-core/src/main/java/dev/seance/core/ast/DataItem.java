package dev.seance.core.ast;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A WORKING-STORAGE entry. An empty {@code pic} means a Group_Item.
 *
 * @param column Original_Column of the data name (used by duplicate-name diagnostics)
 * @param valueColumn Original_Column of the VALUE keyword, or 0 when there is no VALUE clause
 * @param valueLine Original_Line_Number of the VALUE keyword, or 0 when there is no VALUE clause
 */
public record DataItem(int level, String name, Optional<TypedPic> pic, Optional<Value> value, List<DataItem> children,
                       int line, int column, int valueLine, int valueColumn) {

    public DataItem {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(pic, "pic");
        Objects.requireNonNull(value, "value");
        children = List.copyOf(children);
    }

    /** Convenience constructor without positions (tests, generators). */
    public DataItem(int level, String name, Optional<TypedPic> pic, Optional<Value> value, List<DataItem> children) {
        this(level, name, pic, value, children, 0, 0, 0, 0);
    }

    public boolean isGroup() {
        return pic.isEmpty();
    }
}
