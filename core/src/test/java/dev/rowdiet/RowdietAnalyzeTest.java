package dev.rowdiet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RowdietAnalyzeTest {
    private static final Path FIXTURES = Path.of("src", "test", "resources", "fixtures");
    private static final String WASTEFUL = "CREATE TABLE t (a boolean, b bigint, c boolean, d bigint);";

    private static Analysis analyze(RowdietConfig config, String... migrations) {
        SqlSource[] sources = new SqlSource[migrations.length];
        for (int i = 0; i < migrations.length; i++) {
            sources[i] = new SqlSource("V" + (i + 1) + ".sql", migrations[i]);
        }
        return Rowdiet.analyzeSources(List.of(sources), config);
    }

    private static RowdietConfig after(String version) {
        return RowdietConfig.builder().after(version).build();
    }

    @Test
    void aWastefulMigrationIsAFinding() {
        Analysis analysis = Rowdiet.analyze(FIXTURES.resolve("wasteful"));
        assertEquals(1, analysis.findings().size());
        Finding finding = analysis.findings().get(0);
        String file = FIXTURES.resolve("wasteful/V1__init.sql").toString().replace('\\', '/');
        assertEquals(file + ":1", finding.origin().toString());
        assertEquals("account", finding.table());
        assertFalse(finding.added());
        assertEquals(14.0, finding.bytesPerRow());
        assertEquals("move id, created_at above enabled", finding.fix());
        assertEquals(List.of("id", "created_at", "enabled", "priority"), finding.order());
        assertEquals(Optional.of("1"), analysis.cleanAfter());
        assertTrue(analysis.text().startsWith(
                file + ":1: account wastes about 14 bytes per row\n    fix: move id, created_at above enabled\n\n"));
        assertTrue(analysis.github().startsWith("::error file=" + file + ",line=1,title=rowdiet::"));
    }

    @Test
    void severalDirectoriesFormOneSequence(@TempDir Path dir) throws IOException {
        Path first = Files.createDirectories(dir.resolve("first"));
        Path second = Files.createDirectories(dir.resolve("second"));
        Files.writeString(second.resolve("V1.sql"), "CREATE TABLE t (id bigint);");
        Files.writeString(first.resolve("V2.sql"), "ALTER TABLE t ADD COLUMN a boolean, ADD COLUMN b bigint,"
                + " ADD COLUMN c boolean, ADD COLUMN d bigint;");
        Analysis analysis = Rowdiet.analyze(List.of(first, second), after("1"));
        assertEquals(1, analysis.findings().size(), analysis.text());
        assertTrue(analysis.findings().get(0).added());
    }

    @Test
    void aCleanDirectoryHasNoFindings() {
        Analysis analysis = Rowdiet.analyze(FIXTURES.resolve("optimal"));
        assertEquals(List.of(), analysis.findings());
        assertEquals("ok: 1 new table in 1 migration\n", analysis.text());
        assertTrue(analysis.clean());
        assertTrue(analysis.rawJson().contains("\"name\":\"optimal_layout\""));
    }

    @Test
    void afterLeavesOutWhatHasRun() {
        assertEquals(1, analyze(after("0"), WASTEFUL, "SELECT 1").findings().size());
        assertEquals(
                "ok: no columns to check in 1 migration after 1\n",
                analyze(after("1"), WASTEFUL, "SELECT 1").text());
        assertEquals("ok: no migrations after 2\n", analyze(after("2"), WASTEFUL, "SELECT 1").text());
        RowdietException pastTheEnd =
                assertThrows(RowdietException.class, () -> analyze(after("3"), WASTEFUL, "SELECT 1"));
        assertEquals("rowdiet: nothing to check after 3, the newest migration is 2", pastTheEnd.getMessage());
    }

    @Test
    void theReportCanEndWithTheWayToStartLater() {
        Analysis analysis = analyze(RowdietConfig.defaults(), WASTEFUL);
        String hint = "If these migrations have run in production already, leave them out: after 1\n";
        assertEquals(analysis.text() + hint, analysis.text(version -> "after " + version));
        Analysis unversioned =
                Rowdiet.analyzeSources(List.of(new SqlSource("init.sql", WASTEFUL)), RowdietConfig.defaults());
        assertEquals(unversioned.text(), unversioned.text(version -> "after " + version));
    }

    @Test
    void anUnreadableTableWarns() {
        String broken = "CREATE TABLE broken (id bigint,;";
        Analysis analysis = analyze(RowdietConfig.defaults(), broken);
        assertEquals(List.of(), analysis.findings());
        assertTrue(analysis.text().startsWith("V1.sql:1: warning: table broken is not checked"), analysis.text());
        assertTrue(analysis.text().contains("\nno findings, but 1 warning in 1 migration\n"), analysis.text());
        assertFalse(analysis.clean());
        assertEquals(1, analyze(RowdietConfig.defaults(), broken + WASTEFUL).findings().size());
    }

    @Test
    void namesAndFractionsArriveAsTheyAre(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("V1.sql"), "CREATE TABLE \"größe\" (a text, b bigint, c text, d smallint);");
        Finding finding = Rowdiet.analyze(dir).findings().get(0);
        assertEquals("größe", finding.table());
        assertEquals(3.5, finding.bytesPerRow());
        assertEquals(finding.origin() + ": größe: " + finding.fix(), finding.toString());
    }

    @Test
    void deeplyNestedSqlIsAWarning() {
        String nested = "CREATE TABLE country AS SELECT 1" + " UNION ALL SELECT 1".repeat(5000) + ";";
        Analysis analysis = analyze(RowdietConfig.defaults(), nested + WASTEFUL);
        assertEquals(1, analysis.findings().size());
        assertTrue(analysis.text().contains("table country is not checked"), analysis.text());
    }

    @Test
    void readsWhatOnlyPostgresKnows() {
        String migration = "CREATE TABLE booking (a boolean, room bigint, b boolean, during tsrange,"
                + " created_at timestamptz, EXCLUDE USING gist (room WITH =, during WITH &&));";
        Analysis analysis = analyze(RowdietConfig.defaults(), migration);
        assertEquals("booking", analysis.findings().get(0).table());
    }

    @Test
    void assumeTypesTeachUnknownTypes() {
        String migration = "CREATE TABLE t (a boolean, v embedding, b boolean, w embedding);";
        assertTrue(analyze(RowdietConfig.defaults(), migration).text().contains("type embedding is unknown"));
        RowdietConfig taught = RowdietConfig.builder().assumeType("embedding", "fixed:16:d").build();
        assertEquals(List.of("a", "b", "v", "w"), analyze(taught, migration).findings().get(0).order());
    }

    @Test
    void wrongPathsAreErrors(@TempDir Path dir) throws IOException {
        Path empty = Files.createDirectories(dir.resolve("empty"));
        RowdietException missing =
                assertThrows(RowdietException.class, () -> Rowdiet.analyze(empty.resolve("missing")));
        assertTrue(missing.getMessage().startsWith("not a directory: "), missing.getMessage());
        RowdietException noFiles = assertThrows(RowdietException.class, () -> Rowdiet.analyze(empty));
        assertTrue(noFiles.getMessage().startsWith("no .sql files in "), noFiles.getMessage());
        RowdietException second = assertThrows(RowdietException.class, () -> Rowdiet.analyze(
                List.of(FIXTURES.resolve("optimal"), empty), RowdietConfig.defaults()));
        assertEquals("no .sql files in " + empty, second.getMessage());
        RowdietException noDirs = assertThrows(
                RowdietException.class, () -> Rowdiet.analyze(List.of(), RowdietConfig.defaults()));
        assertEquals("no migration directory is given", noDirs.getMessage());
    }

    @Test
    void anErrorOfTheModuleBecomesAnException() {
        RowdietConfig badSpec = RowdietConfig.builder().assumeType("x", "huge").build();
        RowdietException e = assertThrows(RowdietException.class, () -> analyze(badSpec, "SELECT 1"));
        assertTrue(e.getMessage().startsWith("rowdiet: "), e.getMessage());
    }
}
