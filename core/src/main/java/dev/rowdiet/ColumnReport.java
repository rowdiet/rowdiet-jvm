package dev.rowdiet;

/** One column in declared order, with its walk position under the current layout. */
public final class ColumnReport {
    private final String name;
    private final String typeDisplay;
    private final boolean notNull;
    private final boolean knownType;
    private final ColumnKind kind;
    private final long padBefore;
    private final long offset;

    public ColumnReport(String name, String typeDisplay, boolean notNull, boolean knownType, ColumnKind kind,
                        long padBefore, long offset) {
        this.name = name;
        this.typeDisplay = typeDisplay;
        this.notNull = notNull;
        this.knownType = knownType;
        this.kind = kind;
        this.padBefore = padBefore;
        this.offset = offset;
    }

    public String name() {
        return name;
    }

    public String typeDisplay() {
        return typeDisplay;
    }

    public boolean notNull() {
        return notNull;
    }

    public boolean knownType() {
        return knownType;
    }

    public ColumnKind kind() {
        return kind;
    }

    public long padBefore() {
        return padBefore;
    }

    public long offset() {
        return offset;
    }
}
