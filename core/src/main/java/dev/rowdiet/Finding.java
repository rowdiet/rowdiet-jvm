package dev.rowdiet;

import java.util.List;

/** Columns whose order wastes space on every row, and the order that saves it. */
public final class Finding {
    private final Origin origin;
    private final String table;
    private final boolean added;
    private final double bytesPerRow;
    private final String fix;
    private final List<String> order;

    Finding(Origin origin, String table, boolean added, double bytesPerRow, String fix, List<String> order) {
        this.origin = origin;
        this.table = table;
        this.added = added;
        this.bytesPerRow = bytesPerRow;
        this.fix = fix;
        this.order = List.copyOf(order);
    }

    /** The statement to edit. */
    public Origin origin() {
        return origin;
    }

    /** The table, as written. */
    public String table() {
        return table;
    }

    /** Whether the columns join an existing table. */
    public boolean added() {
        return added;
    }

    /** What the edit saves in a typical row. No row gets larger. */
    public double bytesPerRow() {
        return bytesPerRow;
    }

    /** The edit in words, such as {@code move c above b}. */
    public String fix() {
        return fix;
    }

    /** The columns in the order after the edit. */
    public List<String> order() {
        return order;
    }

    @Override
    public String toString() {
        return origin + ": " + table + ": " + fix;
    }
}
