package dev.rowdiet.internal;

import dev.rowdiet.Align;
import dev.rowdiet.Analysis;
import dev.rowdiet.ColumnKind;
import dev.rowdiet.ColumnReport;
import dev.rowdiet.GateResult;
import dev.rowdiet.GateVerdict;
import dev.rowdiet.Note;
import dev.rowdiet.NoteKind;
import dev.rowdiet.OrderStats;
import dev.rowdiet.Origin;
import dev.rowdiet.RowdietException;
import dev.rowdiet.TableReport;
import dev.rowdiet.TableVerdict;
import dev.rowdiet.Tier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Turns the module's output JSON into the typed model; throws {@link RowdietException} on {@code {"error":...}}. */
public final class ModelParser {
    private ModelParser() {
    }

    public static Analysis parse(String rawJson) {
        Object rootValue;
        try {
            rootValue = Json.parse(rawJson);
        } catch (Json.ParseException e) {
            throw new RowdietException("module returned malformed JSON: " + e.getMessage(), e);
        }
        Map<String, Object> root = asObject(rootValue, "$");
        Object error = root.get("error");
        if (error != null) {
            throw new RowdietException("rowdiet: " + error);
        }
        Map<String, Object> analysis = asObject(root.get("analysis"), "analysis");
        List<TableReport> tables = new ArrayList<>();
        for (Object table : asArray(analysis.get("tables"), "analysis.tables")) {
            tables.add(parseTable(asObject(table, "table")));
        }
        List<Note> notes = new ArrayList<>();
        for (Object note : asArray(analysis.get("notes"), "analysis.notes")) {
            notes.add(parseNote(asObject(note, "note")));
        }
        return new Analysis(
                string(root, "rowdiet"),
                string(root, "parser"),
                optionalLong(root, "fail_over"),
                bool(root, "gate_exceeded"),
                root.get("gate") == null ? null : parseGate(asObject(root.get("gate"), "gate")),
                tables,
                notes,
                rawJson);
    }

    private static GateResult parseGate(Map<String, Object> gate) {
        Map<String, TableVerdict> verdicts = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : asObject(gate.get("verdicts"), "gate.verdicts").entrySet()) {
            Map<String, Object> fields = asObject(entry.getValue(), "gate.verdicts[]");
            verdicts.put(entry.getKey(), new TableVerdict(
                    GateVerdict.fromJson(string(fields, "verdict")),
                    optionalLong(fields, "avoidable"),
                    optionalLong(fields, "allowed")));
        }
        return new GateResult(
                bool(gate, "exceeded"),
                verdicts,
                stringList(gate, "orphaned"),
                stringList(gate, "expired"),
                longValue(gate, "skipped_statements"),
                longValue(gate, "incomplete_tables"));
    }

    private static TableReport parseTable(Map<String, Object> table) {
        List<Origin> alteredIn = new ArrayList<>();
        for (Object origin : asArray(table.get("altered_in"), "table.altered_in")) {
            alteredIn.add(parseOrigin(asObject(origin, "table.altered_in[]")));
        }
        List<ColumnReport> columns = new ArrayList<>();
        for (Object column : asArray(table.get("columns"), "table.columns")) {
            columns.add(parseColumn(asObject(column, "table.columns[]")));
        }
        return new TableReport(
                string(table, "name"),
                string(table, "display"),
                parseOrigin(asObject(table.get("origin"), "table.origin")),
                alteredIn,
                bool(table, "ignored"),
                bool(table, "incomplete"),
                Tier.fromJson(string(table, "tier")),
                (int) longValue(table, "natts"),
                bool(table, "any_nullable"),
                columns,
                parseOrderStats(asObject(table.get("current"), "table.current")),
                parseOrderStats(asObject(table.get("suggested"), "table.suggested")),
                stringList(table, "suggested_order"),
                longValue(table, "avoidable_bytes_per_row"),
                stringList(table, "assumed_types"),
                string(table, "layout_signature"),
                longValue(table, "dropped_columns"));
    }

    private static ColumnReport parseColumn(Map<String, Object> column) {
        return new ColumnReport(
                string(column, "name"),
                string(column, "type_display"),
                bool(column, "not_null"),
                bool(column, "known_type"),
                parseKind(asObject(column.get("kind"), "column.kind")),
                longValue(column, "pad_before"),
                longValue(column, "offset"));
    }

    private static ColumnKind parseKind(Map<String, Object> kind) {
        Object fixed = kind.get("fixed");
        if (fixed != null) {
            Map<String, Object> fields = asObject(fixed, "column.kind.fixed");
            return new ColumnKind.Fixed(longValue(fields, "len"), Align.fromJson(string(fields, "align")));
        }
        Object varlena = kind.get("varlena");
        if (varlena != null) {
            Map<String, Object> fields = asObject(varlena, "column.kind.varlena");
            return new ColumnKind.Varlena(Align.fromJson(string(fields, "align")), bool(fields, "proven_short"));
        }
        throw new RowdietException("unknown column kind: " + kind.keySet());
    }

    private static OrderStats parseOrderStats(Map<String, Object> stats) {
        return new OrderStats(
                longValue(stats, "padding"),
                optionalLong(stats, "footprint"),
                optionalLong(stats, "rows_per_page"));
    }

    private static Note parseNote(Map<String, Object> note) {
        return new Note(
                parseOrigin(asObject(note.get("origin"), "note.origin")),
                NoteKind.fromJson(string(note, "kind")),
                string(note, "detail"));
    }

    private static Origin parseOrigin(Map<String, Object> origin) {
        return new Origin(string(origin, "source"), (int) longValue(origin, "line"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asObject(Object value, String path) {
        if (!(value instanceof Map)) {
            throw new RowdietException("module output: expected object at " + path);
        }
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> asArray(Object value, String path) {
        if (!(value instanceof List)) {
            throw new RowdietException("module output: expected array at " + path);
        }
        return (List<Object>) value;
    }

    private static String string(Map<String, Object> object, String key) {
        Object value = object.get(key);
        if (!(value instanceof String)) {
            throw new RowdietException("module output: expected string at " + key);
        }
        return (String) value;
    }

    private static List<String> stringList(Map<String, Object> object, String key) {
        List<String> strings = new ArrayList<>();
        for (Object value : asArray(object.get(key), key)) {
            if (!(value instanceof String)) {
                throw new RowdietException("module output: expected string inside " + key);
            }
            strings.add((String) value);
        }
        return strings;
    }

    private static boolean bool(Map<String, Object> object, String key) {
        Object value = object.get(key);
        if (!(value instanceof Boolean)) {
            throw new RowdietException("module output: expected boolean at " + key);
        }
        return (Boolean) value;
    }

    private static long longValue(Map<String, Object> object, String key) {
        Object value = object.get(key);
        if (!(value instanceof Long)) {
            throw new RowdietException("module output: expected integer at " + key);
        }
        return (Long) value;
    }

    private static Long optionalLong(Map<String, Object> object, String key) {
        Object value = object.get(key);
        if (value == null) {
            return null;
        }
        if (!(value instanceof Long)) {
            throw new RowdietException("module output: expected integer or null at " + key);
        }
        return (Long) value;
    }
}
