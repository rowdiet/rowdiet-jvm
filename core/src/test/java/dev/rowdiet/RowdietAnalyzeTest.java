package dev.rowdiet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rowdiet.internal.ModelParser;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;

/** Expected numbers come from the rowdiet CLI (sqlparser backend) run over the same fixtures. */
class RowdietAnalyzeTest {
    private static final Path FIXTURES = Path.of("src", "test", "resources", "fixtures");

    private static RowdietConfig gated() {
        return RowdietConfig.builder().failOver(0).build();
    }

    @Test
    void optimalTableHasNoAvoidablePadding() {
        Analysis analysis = Rowdiet.analyze(List.of(FIXTURES.resolve("optimal")), gated());
        assertFalse(analysis.gateExceeded());
        assertEquals("sqlparser", analysis.parser());
        assertFalse(analysis.rowdietVersion().isEmpty());
        assertEquals(OptionalLong.of(0), analysis.failOver());
        assertEquals(1, analysis.tables().size());
        TableReport table = analysis.tables().get(0);
        assertEquals("optimal_layout", table.name());
        assertEquals(Tier.EXACT, table.tier());
        assertEquals(0, table.avoidableBytesPerRow());
        assertEquals(List.of(), analysis.notes());
    }

    @Test
    void wastefulTableFoldsAltersAndMatchesCliNumbers() {
        Analysis analysis = Rowdiet.analyze(List.of(FIXTURES.resolve("wasteful")), gated());
        assertTrue(analysis.gateExceeded());
        TableReport table = analysis.tables().get(0);
        assertEquals("wasteful_layout", table.name());
        assertEquals("wasteful_layout", table.display());
        assertEquals(0, table.droppedColumns());
        assertEquals("V1__init.sql", table.origin().source());
        assertEquals(1, table.origin().line());
        assertEquals(4, table.natts());
        assertEquals(Tier.EXACT, table.tier());
        assertEquals(8, table.avoidableBytesPerRow());
        assertEquals(14, table.current().padding());
        assertEquals(OptionalLong.of(56), table.current().footprint());
        assertEquals(OptionalLong.of(136), table.current().rowsPerPage());
        assertEquals(0, table.suggested().padding());
        assertEquals(OptionalLong.of(48), table.suggested().footprint());
        assertEquals(OptionalLong.of(157), table.suggested().rowsPerPage());
        assertEquals(List.of("id", "created_at", "enabled", "priority"), table.suggestedOrder());
        assertEquals(2, table.alteredIn().size());
        assertEquals("V2__add_columns.sql", table.alteredIn().get(0).source());
        assertTrue(table.anyNullable());
        ColumnReport enabled = table.columns().get(0);
        assertEquals("enabled", enabled.name());
        assertTrue(enabled.kind() instanceof ColumnKind.Fixed);
        assertEquals(1, ((ColumnKind.Fixed) enabled.kind()).len());
        assertEquals(Align.CHAR, enabled.kind().align());
        ColumnReport id = table.columns().get(1);
        assertEquals(7, id.padBefore());
        assertEquals(8, id.offset());
        assertTrue(id.notNull());
        assertEquals(Align.DOUBLE, id.kind().align());
    }

    @Test
    void brokenSqlYieldsSkippedStatementNoteNotException() {
        Analysis analysis = Rowdiet.analyze(List.of(FIXTURES.resolve("broken")), gated());
        assertFalse(analysis.gateExceeded());
        assertEquals(1, analysis.tables().size());
        assertEquals("fine_layout", analysis.tables().get(0).name());
        assertEquals(1, analysis.notes().size());
        Note note = analysis.notes().get(0);
        assertEquals(NoteKind.SKIPPED_STATEMENT, note.kind());
        assertEquals("V1__broken.sql", note.origin().source());
        assertEquals(1, note.origin().line());
        assertTrue(note.detail().contains("table not analyzed"));
    }

    @Test
    void unknownTypeIsAssumedListedAndRendered() {
        Analysis analysis = Rowdiet.analyze(List.of(FIXTURES.resolve("unknown")), gated());
        assertTrue(analysis.gateExceeded());
        TableReport table = analysis.tables().get(0);
        assertEquals(Tier.ESTIMATE, table.tier());
        assertEquals(4, table.avoidableBytesPerRow());
        assertEquals(List.of("frobnicator_state"), table.assumedTypes());
        assertEquals(NoteKind.UNKNOWN_TYPE, analysis.notes().get(0).kind());
        ColumnReport state = table.columns().get(0);
        assertFalse(state.knownType());
        assertTrue(state.kind() instanceof ColumnKind.Varlena);
        assertFalse(table.current().footprint().isPresent());
        String report = TextReport.render(analysis);
        assertTrue(report.contains("⚠ assumed varlena/int-aligned"));
        assertTrue(report.contains("FAIL: 1 table(s) over the fail-over gate"));
    }

    @Test
    void assumeTypesTeachUnknownColumns() {
        RowdietConfig taught = RowdietConfig.builder().failOver(0).assumeType("vector", "fixed:16:d").build();
        Analysis withAssume = Rowdiet.analyze(List.of(FIXTURES.resolve("assumed")), taught);
        assertFalse(withAssume.gateExceeded());
        assertEquals(Tier.EXACT, withAssume.tables().get(0).tier());
        assertEquals(0, withAssume.tables().get(0).avoidableBytesPerRow());
        Analysis withoutAssume = Rowdiet.analyze(List.of(FIXTURES.resolve("assumed")), gated());
        assertTrue(withoutAssume.gateExceeded());
        assertEquals(Tier.ESTIMATE, withoutAssume.tables().get(0).tier());
        assertEquals(4, withoutAssume.tables().get(0).avoidableBytesPerRow());
    }

    @Test
    void tableNamesAreFoldKeysWithDisplayPreserved() {
        Analysis analysis = Rowdiet.analyzeSources(
                List.of(new SqlSource(
                        "V1__init.sql",
                        "CREATE TABLE MyCamel (enabled boolean, id bigint NOT NULL);"
                                + " CREATE TABLE \"Quoted\" (enabled boolean, id bigint NOT NULL);")),
                gated());
        TableReport camel = analysis.tables().get(0);
        assertEquals("mycamel", camel.name());
        assertEquals("MyCamel", camel.display());
        TableReport quoted = analysis.tables().get(1);
        assertEquals("Quoted", quoted.name());
        assertEquals("\"Quoted\"", quoted.display());
    }

    @Test
    void degradedAnalysisWarnsByDefaultAndGatesWhenStrict() {
        List<SqlSource> sources = List.of(
                new SqlSource("V1__bad.sql", "CREATE TABLE broken (id bigint,;"),
                new SqlSource("V2__ok.sql", "CREATE TABLE fine (id bigint NOT NULL);"));
        Analysis lenient = Rowdiet.analyzeSources(sources, gated());
        assertFalse(lenient.gateExceeded());
        GateResult gate = lenient.gate().orElseThrow();
        assertTrue(gate.degraded());
        assertEquals(1, gate.skippedStatements());
        assertEquals(0, gate.incompleteTables());
        assertTrue(TextReport.render(lenient)
                .contains("degraded: 1 statement(s) skipped, 0 table(s) incomplete"));
        Analysis strict = Rowdiet.analyzeSources(
                sources, RowdietConfig.builder().failOver(0).failOnDegraded(true).build());
        assertTrue(strict.gateExceeded());
        assertTrue(TextReport.render(strict).contains("FAIL: degraded analysis (failOnDegraded)"));
    }

    @Test
    void degradedHintClauseTogglesWhileTheAggregateLineAlwaysShows() {
        Analysis analysis = Rowdiet.analyzeSources(
                List.of(new SqlSource("V1__tmpl.sql", "CREATE TABLE child_tmpl (LIKE never_seen_parent);")),
                gated());
        GateResult gate = analysis.gate().orElseThrow();
        assertTrue(gate.degraded());
        assertEquals(1, gate.incompleteTables());
        String aggregate = "degraded: 0 statement(s) skipped, 1 table(s) incomplete";
        String clause = " — enable failOnDegraded to gate on this";
        String warn = TextReport.render(analysis, false);
        String strict = TextReport.render(analysis, true);
        assertTrue(warn.contains(aggregate + clause), warn);
        assertTrue(strict.contains(aggregate), strict);
        assertFalse(strict.contains(clause), strict);
    }

    @Test
    void analyzeSourcesUsesGivenNames() {
        Analysis analysis = Rowdiet.analyzeSources(
                List.of(new SqlSource("inline.sql", "CREATE TABLE t (id bigint NOT NULL);")),
                RowdietConfig.defaults());
        assertEquals("inline.sql", analysis.tables().get(0).origin().source());
        assertFalse(analysis.failOver().isPresent());
        assertFalse(analysis.gateExceeded());
    }

    @Test
    void moduleErrorEnvelopeBecomesException() {
        String output = Rowdiet.lintJson("not json");
        assertTrue(output.contains("\"error\""));
        RowdietException e = assertThrows(RowdietException.class, () -> ModelParser.parse(output));
        assertTrue(e.getMessage().contains("bad input JSON"));
    }

    @Test
    void missingBackendGivesActionableError() {
        RowdietConfig pgExact = RowdietConfig.builder().parser(RowdietConfig.PARSER_PG_EXACT).build();
        RowdietException e = assertThrows(
                RowdietException.class,
                () -> Rowdiet.analyzeSources(
                        List.of(new SqlSource("V1__x.sql", "CREATE TABLE t (id bigint);")),
                        pgExact));
        assertTrue(e.getMessage().contains("no 'pg-exact' backend"));
        assertTrue(e.getMessage().contains("available: [sqlparser]"));
        assertTrue(e.getMessage().contains("rowdiet-jvm-pgexact"));
    }

    @Test
    void missingDirectoryThrows() {
        RowdietException e = assertThrows(
                RowdietException.class,
                () -> Rowdiet.analyze(List.of(FIXTURES.resolve("does-not-exist")), RowdietConfig.defaults()));
        assertTrue(e.getMessage().contains("not a directory"));
    }

    @Test
    void rawJsonCarriesTheModuleEnvelope() {
        Analysis analysis = Rowdiet.analyze(List.of(FIXTURES.resolve("optimal")), gated());
        assertTrue(analysis.rawJson().contains("\"gate_exceeded\":false"));
        assertTrue(analysis.rawJson().contains("\"parser\":\"sqlparser\""));
    }

    @Test
    void partlyKnownTablesRenderAsNotAnalyzable() {
        String ddl = "CREATE TABLE altered_in_do (a boolean, b bigint NOT NULL);\n"
                + "DO $$ BEGIN ALTER TABLE altered_in_do ADD COLUMN c int; END $$;\n"
                + "CREATE TABLE child (a boolean, b bigint NOT NULL) INHERITS (altered_in_do);";
        String report = TextReport.render(Rowdiet.analyzeSources(List.of(new SqlSource("V1.sql", ddl)), gated()));
        assertTrue(report.contains("◌ altered_in_do (V1.sql:1) — columns not fully known — not analyzable\n"), report);
        assertTrue(report.contains("◌ child (V1.sql:3) — columns not fully known — not analyzable\n"), report);
    }
}
