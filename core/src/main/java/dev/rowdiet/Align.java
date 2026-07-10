package dev.rowdiet;

/** Postgres attalign of a column's type. */
public enum Align {
    CHAR("char", 1),
    SHORT("short", 2),
    INT("int", 4),
    DOUBLE("double", 8);

    private final String jsonName;
    private final int bytes;

    Align(String jsonName, int bytes) {
        this.jsonName = jsonName;
        this.bytes = bytes;
    }

    public int bytes() {
        return bytes;
    }

    public static Align fromJson(String value) {
        for (Align align : values()) {
            if (align.jsonName.equals(value)) {
                return align;
            }
        }
        throw new RowdietException("unknown align: " + value);
    }
}
