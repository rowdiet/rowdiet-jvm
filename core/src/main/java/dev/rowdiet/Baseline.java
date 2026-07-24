package dev.rowdiet;

import dev.rowdiet.internal.InputJson;
import dev.rowdiet.internal.Json;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * The committed freeze-known-debt file: per-table accepted avoidable-bytes allowances pinned to
 * layout signatures, with {@code failOver} as the default gate for unbaselined (new) tables.
 * The JSON form is byte-compatible with the files the rowdiet CLI reads and writes
 * ({@code --baseline} / {@code --update-baseline} / {@code --accept}); gate evaluation itself
 * happens inside the module — pass a baseline via {@link RowdietConfig.Builder#baseline}.
 */
public final class Baseline {
    // serde's BTreeMap<String,_> orders keys by UTF-8 byte order (Rust String Ord); Java's natural
    // String order is UTF-16 code units, which inverts for supplementary-plane vs U+E000–U+FFFF
    // keys. Order the table map by UTF-8 so the pretty output stays byte-identical to the CLI.
    private static final Comparator<String> BY_UTF8 = (a, b) -> {
        byte[] x = a.getBytes(StandardCharsets.UTF_8);
        byte[] y = b.getBytes(StandardCharsets.UTF_8);
        int shared = Math.min(x.length, y.length);
        for (int i = 0; i < shared; i++) {
            int c = Integer.compare(x[i] & 0xff, y[i] & 0xff);
            if (c != 0) {
                return c;
            }
        }
        return Integer.compare(x.length, y.length);
    };

    private final String rowdietVersion;
    private final long failOver;
    private final TreeMap<String, Entry> tables;

    private Baseline(String rowdietVersion, long failOver, TreeMap<String, Entry> tables) {
        this.rowdietVersion = rowdietVersion;
        this.failOver = failOver;
        this.tables = tables;
    }

    public static final class Entry {
        private final long bytes;
        private final String layout;

        public Entry(long bytes, String layout) {
            this.bytes = bytes;
            this.layout = Objects.requireNonNull(layout, "layout");
        }

        /** Accepted avoidable bytes/row, in force while {@code layout} still describes the table. */
        public long bytes() {
            return bytes;
        }

        /** The table's layout signature at acceptance time. */
        public String layout() {
            return layout;
        }
    }

    public String rowdietVersion() {
        return rowdietVersion;
    }

    /** Default gate for tables without an entry — every table added after baselining. */
    public long failOver() {
        return failOver;
    }

    public Map<String, Entry> tables() {
        return Collections.unmodifiableMap(tables);
    }

    /**
     * Full-rewrite baselining: entries for every non-ignored table still over {@code failOver},
     * at current bytes and signature; orphaned and expired entries vanish by construction.
     */
    public static Baseline fromAnalysis(Analysis analysis, long failOver) {
        TreeMap<String, Entry> tables = new TreeMap<>(BY_UTF8);
        for (TableReport table : analysis.tables()) {
            if (!table.ignored() && table.avoidableBytesPerRow() > failOver) {
                tables.put(table.name(), new Entry(table.avoidableBytesPerRow(), table.layoutSignature()));
            }
        }
        return new Baseline(analysis.rowdietVersion(), failOver, tables);
    }

    /**
     * Surgical acceptance: refreshes exactly the named tables' entries to their current bytes and
     * signature, pruning an entry whose table now meets this file's {@code failOver} (baselines
     * list only debt). Names match the fold key or the as-written display spelling; anything
     * absent from the analysis (or ignored) throws. The returned file is byte-identical outside
     * the named entries, save the writer-version stamp.
     */
    public Baseline accept(Analysis analysis, List<String> names) {
        TreeMap<String, Entry> updated = new TreeMap<>(BY_UTF8);
        updated.putAll(tables);
        for (String name : names) {
            TableReport table = analysis.tables().stream()
                    .filter(t -> !t.ignored() && (t.name().equals(name) || t.display().equals(name)))
                    .findFirst()
                    .orElseThrow(() -> new RowdietException(
                            "cannot accept `" + name + "`: no such table in the analyzed DDL (or it is ignored)"));
            if (table.avoidableBytesPerRow() > failOver) {
                updated.put(table.name(), new Entry(table.avoidableBytesPerRow(), table.layoutSignature()));
            } else {
                updated.remove(table.name());
            }
        }
        return new Baseline(analysis.rowdietVersion(), failOver, updated);
    }

    public static Baseline read(Path file) {
        String text;
        try {
            text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RowdietException("baseline " + file + ": " + e.getMessage(), e);
        }
        try {
            return parse(text);
        } catch (RowdietException e) {
            throw new RowdietException("baseline " + file + ": " + e.getMessage(), e);
        }
    }

    public static Baseline parse(String json) {
        Object rootValue;
        try {
            rootValue = Json.parse(json);
        } catch (Json.ParseException e) {
            throw new RowdietException("malformed JSON: " + e.getMessage(), e);
        }
        if (!(rootValue instanceof Map)) {
            throw new RowdietException("expected a JSON object");
        }
        Map<?, ?> root = (Map<?, ?>) rootValue;
        Object version = root.get("rowdiet");
        Object failOver = root.get("fail_over");
        if (!(failOver instanceof Long)) {
            throw new RowdietException("expected integer fail_over");
        }
        Object tablesValue = root.get("tables");
        if (!(tablesValue instanceof Map)) {
            throw new RowdietException("expected tables object");
        }
        TreeMap<String, Entry> tables = new TreeMap<>(BY_UTF8);
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) tablesValue).entrySet()) {
            if (!(entry.getValue() instanceof Map)) {
                throw new RowdietException("expected object entry for table " + entry.getKey());
            }
            Map<?, ?> fields = (Map<?, ?>) entry.getValue();
            Object bytes = fields.get("bytes");
            Object layout = fields.get("layout");
            if (!(bytes instanceof Long) || !(layout instanceof String)) {
                throw new RowdietException("expected {bytes, layout} for table " + entry.getKey());
            }
            tables.put((String) entry.getKey(), new Entry((Long) bytes, (String) layout));
        }
        return new Baseline(version instanceof String ? (String) version : "", (Long) failOver, tables);
    }

    /** Serializes exactly like the CLI writes (serde pretty, 2-space indent, trailing newline). */
    public String toJson() {
        StringBuilder sb = new StringBuilder(128);
        sb.append("{\n  \"rowdiet\": ");
        InputJson.appendString(sb, rowdietVersion);
        sb.append(",\n  \"fail_over\": ").append(failOver).append(",\n  \"tables\": ");
        if (tables.isEmpty()) {
            sb.append("{}");
        } else {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<String, Entry> table : tables.entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                sb.append("\n    ");
                InputJson.appendString(sb, table.getKey());
                sb.append(": {\n      \"bytes\": ").append(table.getValue().bytes());
                sb.append(",\n      \"layout\": ");
                InputJson.appendString(sb, table.getValue().layout());
                sb.append("\n    }");
            }
            sb.append("\n  }");
        }
        sb.append("\n}\n");
        return sb.toString();
    }

    public void write(Path file) {
        try {
            Files.write(file, toJson().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new RowdietException("baseline " + file + ": " + e.getMessage(), e);
        }
    }

    /** Compact form for the module's input JSON. */
    public void appendCompactTo(StringBuilder sb) {
        sb.append("{\"rowdiet\":");
        InputJson.appendString(sb, rowdietVersion);
        sb.append(",\"fail_over\":").append(failOver).append(",\"tables\":{");
        boolean first = true;
        for (Map.Entry<String, Entry> table : tables.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            InputJson.appendString(sb, table.getKey());
            sb.append(":{\"bytes\":").append(table.getValue().bytes()).append(",\"layout\":");
            InputJson.appendString(sb, table.getValue().layout());
            sb.append('}');
        }
        sb.append("}}");
    }
}
