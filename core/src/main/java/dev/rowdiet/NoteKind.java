package dev.rowdiet;

/** Diagnostic categories; the wasm module is version-locked into this jar, so the set is closed. */
public enum NoteKind {
    SKIPPED_STATEMENT("skipped_statement", "skipped"),
    ALTER_UNKNOWN_TABLE("alter_unknown_table", "unknown-table"),
    ALTER_SKIPPED_TABLE("alter_skipped_table", "skipped-table"),
    CTAS_SKIPPED("ctas_skipped", "ctas"),
    INCOMPLETE_COLUMNS("incomplete_columns", "incomplete"),
    DROPPED_COLUMN("dropped_column", "dropped-column"),
    UNKNOWN_TYPE("unknown_type", "unknown-type"),
    REDEFINED("redefined", "redefined"),
    DUPLICATE_COLUMN("duplicate_column", "duplicate-column"),
    UNKNOWN_COLUMN("unknown_column", "unknown-column"),
    DO_BLOCK_DDL("do_block_ddl", "do-block"),
    UNUSED_IGNORE_MARKER("unused_ignore_marker", "unused-ignore"),
    TEMP_TABLE_SKIPPED("temp_table_skipped", "temp-table");

    private final String jsonName;
    private final String label;

    NoteKind(String jsonName, String label) {
        this.jsonName = jsonName;
        this.label = label;
    }

    /** Short label used in rendered reports, mirroring the CLI. */
    public String label() {
        return label;
    }

    public static NoteKind fromJson(String value) {
        for (NoteKind kind : values()) {
            if (kind.jsonName.equals(value)) {
                return kind;
            }
        }
        throw new RowdietException("unknown note kind: " + value);
    }
}
