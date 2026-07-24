package dev.rowdiet.pgexact;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rowdiet.Analysis;
import dev.rowdiet.Note;
import dev.rowdiet.NoteKind;
import dev.rowdiet.Rowdiet;
import dev.rowdiet.RowdietConfig;
import dev.rowdiet.SqlSource;
import dev.rowdiet.TableReport;
import dev.rowdiet.Tier;
import java.util.List;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;

/** Expected numbers come from the rowdiet CLI with {@code --parser pg-exact} over the same DDL. */
class PgExactBackendTest {
    private static RowdietConfig pgExact() {
        return RowdietConfig.builder().failOver(0).parser(RowdietConfig.PARSER_PG_EXACT).build();
    }

    @Test
    void badSqlRoundTripsThroughWasmExceptionHandling() {
        Analysis analysis = Rowdiet.analyzeSources(
                List.of(
                        new SqlSource("V1__bad.sql", "CREATE TABLE oops (id bigint,;"),
                        new SqlSource("V2__ok.sql", "CREATE TABLE fine (a boolean, b bigint);")),
                pgExact());
        assertEquals("pg-exact", analysis.parser());
        assertEquals(1, analysis.notes().size());
        Note note = analysis.notes().get(0);
        assertEquals(NoteKind.SKIPPED_STATEMENT, note.kind());
        assertTrue(note.detail().contains("syntax error"));
        assertEquals("V1__bad.sql", note.origin().source());
        assertEquals(1, analysis.tables().size());
        assertEquals("fine", analysis.tables().get(0).name());
        assertFalse(analysis.gateExceeded());
    }

    @Test
    void wastefulNumbersMatchTheCliOracle() {
        Analysis analysis = Rowdiet.analyzeSources(
                List.of(new SqlSource(
                        "V1__init.sql",
                        "CREATE TABLE wasteful_layout (enabled boolean, id bigint NOT NULL,"
                                + " priority boolean, created_at timestamptz);")),
                pgExact());
        assertTrue(analysis.gateExceeded());
        TableReport table = analysis.tables().get(0);
        assertEquals(4, table.natts());
        assertEquals(Tier.EXACT, table.tier());
        assertEquals(8, table.avoidableBytesPerRow());
        assertEquals(14, table.current().padding());
        assertEquals(OptionalLong.of(56), table.current().footprint());
        assertEquals(OptionalLong.of(136), table.current().rowsPerPage());
        assertEquals(OptionalLong.of(48), table.suggested().footprint());
        assertEquals(List.of("id", "created_at", "enabled", "priority"), table.suggestedOrder());
        assertEquals("int8", table.columns().get(1).typeDisplay());
    }

    @Test
    void foldKeysAreBackendIdentical() {
        Analysis analysis = Rowdiet.analyzeSources(
                List.of(new SqlSource("V1__init.sql", "CREATE TABLE MyCamel (enabled boolean, id bigint NOT NULL);")),
                pgExact());
        assertEquals("mycamel", analysis.tables().get(0).name());
    }

    @Test
    void parsesSyntaxTheSqlparserBackendSkips() {
        List<SqlSource> sources = List.of(new SqlSource(
                "V1__booking.sql",
                "CREATE TABLE booking (room int NOT NULL, during tsrange NOT NULL,"
                        + " EXCLUDE USING gist (room WITH =, during WITH &&));"));
        Analysis viaPgExact = Rowdiet.analyzeSources(sources, pgExact());
        assertEquals(List.of(), viaPgExact.notes());
        assertEquals(1, viaPgExact.tables().size());
        assertEquals("booking", viaPgExact.tables().get(0).name());
        assertEquals(Tier.ESTIMATE, viaPgExact.tables().get(0).tier());
        Analysis viaSqlparser = Rowdiet.analyzeSources(
                sources, RowdietConfig.builder().failOver(0).build());
        assertEquals(List.of(), viaSqlparser.tables());
        assertEquals(NoteKind.SKIPPED_STATEMENT, viaSqlparser.notes().get(0).kind());
    }
}
