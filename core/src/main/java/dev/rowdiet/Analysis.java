package dev.rowdiet;

import java.util.List;
import java.util.OptionalLong;

/** The full result of one lint run: typed model plus the module's raw JSON envelope. */
public final class Analysis {
    private final String rowdietVersion;
    private final String parser;
    private final Long failOver;
    private final boolean gateExceeded;
    private final List<TableReport> tables;
    private final List<Note> notes;
    private final String rawJson;

    public Analysis(String rowdietVersion, String parser, Long failOver, boolean gateExceeded,
                    List<TableReport> tables, List<Note> notes, String rawJson) {
        this.rowdietVersion = rowdietVersion;
        this.parser = parser;
        this.failOver = failOver;
        this.gateExceeded = gateExceeded;
        this.tables = List.copyOf(tables);
        this.notes = List.copyOf(notes);
        this.rawJson = rawJson;
    }

    /** Version of the embedded rowdiet module. */
    public String rowdietVersion() {
        return rowdietVersion;
    }

    /** Parser backend baked into the embedded module ({@code sqlparser} in this artifact). */
    public String parser() {
        return parser;
    }

    /** The gate threshold this analysis ran with, if any. */
    public OptionalLong failOver() {
        return failOver == null ? OptionalLong.empty() : OptionalLong.of(failOver);
    }

    /** True when any non-ignored table's avoidable bytes/row exceed {@link #failOver()}. */
    public boolean gateExceeded() {
        return gateExceeded;
    }

    public List<TableReport> tables() {
        return tables;
    }

    public List<Note> notes() {
        return notes;
    }

    /** The module's output JSON, unmodified — same envelope as the CLI's {@code --format json}. */
    public String rawJson() {
        return rawJson;
    }
}
