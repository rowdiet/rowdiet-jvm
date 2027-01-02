package dev.rowdiet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RowdietAnalyzeTest {
    private static final Path FIXTURES = Path.of("src", "test", "resources", "fixtures");
    private static final String WASTEFUL = "CREATE TABLE t (a boolean, b bigint, c boolean, d bigint);";
    private static final String FIXED = "CREATE TABLE t (a boolean, c boolean, b bigint, d bigint);";

    private static Analysis analyze(RowdietConfig config, String... migrations) {
        SqlSource[] sources = new SqlSource[migrations.length];
        for (int i = 0; i < migrations.length; i++) {
            sources[i] = new SqlSource("V" + (i + 1) + ".sql", migrations[i]);
        }
        return Rowdiet.analyzeSources(List.of(sources), config);
    }

    private static Analysis analyze(Path... migrationDirs) {
        return Rowdiet.analyze(List.of(migrationDirs), RowdietConfig.defaults());
    }

    private static List<String> sql(List<SqlSource> sources) {
        return sources.stream().map(source -> source.name() + ": " + source.sql()).collect(Collectors.toList());
    }

    private static RowdietConfig after(String version) {
        return RowdietConfig.defaults().after(version);
    }

    @Test
    void aWastefulMigrationIsAFinding() {
        Analysis analysis = analyze(FIXTURES.resolve("wasteful"));
        assertEquals(Analysis.Status.FINDINGS, analysis.status());
        String file = FIXTURES.resolve("wasteful/V1__init.sql").toString().replace('\\', '/');
        String finding = file + ":1: account wastes about 14 bytes per row\n"
                + "    fix: move id, created_at above enabled\n";
        assertTrue(analysis.text().startsWith(finding), analysis.text());
        assertTrue(analysis.json().contains("\"order\":[\"id\",\"created_at\",\"enabled\",\"priority\"]"));
    }

    @Test
    void githubGetsACommandForEachFindingAndWarning() {
        Analysis analysis = analyze(RowdietConfig.defaults(), WASTEFUL + "\nCREATE TABLE u (e wat_type);");
        List<String> commands = analysis.githubCommands();
        assertEquals(2, commands.size(), commands.toString());
        String finding = "::error file=V1.sql,line=1,title=rowdiet::V1.sql:1: t wastes about 8 bytes per row%0A";
        assertTrue(commands.get(0).startsWith(finding), commands.get(0));
        assertTrue(commands.get(1).startsWith("::warning file=V1.sql,line=2,title=rowdiet::"), commands.get(1));
        assertEquals(List.of(), analyze(RowdietConfig.defaults(), "SELECT 1").githubCommands());
    }

    @Test
    void severalDirectoriesFormOneSequence(@TempDir Path dir) throws IOException {
        Path first = Files.createDirectories(dir.resolve("first"));
        Path second = Files.createDirectories(dir.resolve("second"));
        Files.writeString(second.resolve("V1.sql"), "CREATE TABLE t (id bigint);");
        Files.writeString(first.resolve("V2.sql"), "ALTER TABLE t ADD COLUMN a boolean, ADD COLUMN b bigint,"
                + " ADD COLUMN c boolean, ADD COLUMN d bigint;");
        Analysis analysis = Rowdiet.analyze(List.of(first, second), after("1"));
        assertTrue(analysis.text().contains("the columns added to t waste about 8 bytes"), analysis.text());
    }

    @Test
    void aCleanDirectoryHasNoFindings() {
        Analysis analysis = analyze(FIXTURES.resolve("optimal"));
        assertEquals(Analysis.Status.CLEAN, analysis.status());
        assertEquals("ok: 1 new table in 1 migration\n", analysis.text());
    }

    @Test
    void aFixReturnsTheNewTextsAndChecksThem() {
        // The table comes with a byte order mark, and some characters take more than one byte.
        String table = "\ufeffCREATE TABLE größe (a boolean, \"✓\" bigint, c boolean, d bigint);\r\n";
        List<SqlSource> sources = List.of(
                new SqlSource("V1.sql", WASTEFUL),
                new SqlSource("V2.sql", table),
                new SqlSource("V3.sql", "SELECT 1;"));
        Fixed fixed = Rowdiet.fixSources(sources, after("1"), "1");
        String log = "fixed V2.sql:1: move c above ✓\nCode in other places that uses these columns by position ";
        assertTrue(fixed.edits().startsWith(log), fixed.edits());
        String moved = "\ufeffCREATE TABLE größe (a boolean, c boolean, \"✓\" bigint, d bigint);\r\n";
        assertEquals(List.of("V2.sql: " + moved), sql(fixed.changed()));
        assertEquals("ok: 1 new table in 2 migrations after 1\n", fixed.analysis().text());
        List<SqlSource> all = Rowdiet.fixSources(sources, RowdietConfig.defaults(), "none").changed();
        assertEquals(List.of("V1.sql: " + FIXED, "V2.sql: " + moved), sql(all));
    }

    @Test
    void aFixLeavesWhatItCannotDo() {
        SqlSource byPosition = new SqlSource("V1.sql", WASTEFUL + " INSERT INTO t VALUES (true, 1, true, 2);");
        Fixed fixed = Rowdiet.fixSources(List.of(byPosition), RowdietConfig.defaults(), "none");
        assertEquals("", fixed.edits());
        assertEquals(List.of(), fixed.changed());
        assertEquals(Analysis.Status.FINDINGS, fixed.analysis().status());
        assertTrue(fixed.analysis().text().contains("\nWhat is left needs an edit by hand: "), fixed.analysis().text());
    }

    @Test
    void aFixCannotBeginBeforeTheCheck() {
        List<SqlSource> sources = List.of(new SqlSource("V1.sql", WASTEFUL), new SqlSource("V2.sql", "SELECT 1;"));
        RowdietException error = assertThrows(
                RowdietException.class, () -> Rowdiet.fixSources(sources, after("2"), "1"));
        assertEquals(
                "rowdiet: `after` says that the migrations up to 2 have run, so the edits cannot begin before that",
                error.getMessage());
        assertThrows(NullPointerException.class, () -> Rowdiet.fixSources(sources, after("1"), null));
    }

    @Test
    void onlyABuildPluginNamesACommandForTheEdits() {
        String text = analyze(RowdietConfig.defaults(), WASTEFUL).text();
        assertTrue(text.endsWith("leave them out: RowdietConfig.defaults().after(\"1\")\n"), text);
        RowdietConfig plugin =
                RowdietConfig.defaults().shownAs("after: {}", "fix {}").after(null).assumeTypes(Map.of());
        String shown = analyze(plugin, WASTEFUL).text();
        assertTrue(shown.endsWith("leave them out: after: 1\nIf none of the checked migrations has run in production,"
                + " let rowdiet make the edits: fix none\n"), shown);
    }

    @Test
    void afterLeavesOutWhatHasRun() {
        assertEquals(Analysis.Status.FINDINGS, analyze(after("0"), WASTEFUL, "SELECT 1").status());
        assertEquals(
                "ok: no columns to check in 1 migration after 1\n",
                analyze(after("1"), WASTEFUL, "SELECT 1").text());
        assertEquals("ok: no migrations after 2\n", analyze(after("2"), WASTEFUL, "SELECT 1").text());
        RowdietException pastTheEnd =
                assertThrows(RowdietException.class, () -> analyze(after("3"), WASTEFUL, "SELECT 1"));
        assertEquals("rowdiet: nothing to check after 3, the newest migration is 2", pastTheEnd.getMessage());
    }

    @Test
    void anUnreadableTableWarns() {
        String broken = "CREATE TABLE broken (id bigint,;";
        Analysis analysis = analyze(RowdietConfig.defaults(), broken);
        assertEquals(Analysis.Status.WARNINGS, analysis.status());
        assertTrue(analysis.text().startsWith("V1.sql:1: warning: table broken is not checked"), analysis.text());
        assertTrue(analysis.text().contains("\nno findings, but 1 warning in 1 migration\n"), analysis.text());
        assertTrue(
                analysis.text().endsWith("leave them out: RowdietConfig.defaults().after(\"1\")\n"), analysis.text());
        assertEquals(Analysis.Status.FINDINGS, analyze(RowdietConfig.defaults(), broken + WASTEFUL).status());
    }

    @Test
    void textArrivesAsItIs() {
        String migration = "CREATE TABLE \"gr\u00f6\u00dfe \ud83d\ude00 \\ \u0001\" (\r\n"
                + "\ta text,\n\tb bigint, c text, d smallint);";
        String text = analyze(RowdietConfig.defaults(), migration).text();
        assertTrue(text.startsWith("V1.sql:1: \"gr\u00f6\u00dfe \ud83d\ude00 \\\\ \\u{1}\" wastes about"), text);
    }

    @Test
    void deeplyNestedSqlIsAWarning() {
        String nested = "CREATE TABLE country AS SELECT 1" + " UNION ALL SELECT 1".repeat(5000) + ";";
        Analysis analysis = analyze(RowdietConfig.defaults(), nested + WASTEFUL);
        assertTrue(analysis.text().contains("table country is not checked"), analysis.text());
        assertEquals(Analysis.Status.FINDINGS, analysis.status());
    }

    @Test
    void readsWhatOnlyPostgresKnows() {
        String migration = "CREATE TABLE booking (a boolean, room bigint, b boolean, during tsrange,"
                + " created_at timestamptz, EXCLUDE USING gist (room WITH =, during WITH &&));";
        Analysis analysis = analyze(RowdietConfig.defaults(), migration);
        assertTrue(analysis.text().contains("booking wastes about"), analysis.text());
    }

    @Test
    void assumeTypesTeachUnknownTypes() {
        String migration = "CREATE TABLE t (a boolean, v embedding, b boolean, w embedding);";
        assertTrue(analyze(RowdietConfig.defaults(), migration).text().contains("type embedding is unknown"));
        RowdietConfig taught = RowdietConfig.defaults().assumeTypes(Map.of("embedding", "fixed:16:d"));
        assertTrue(analyze(taught, migration).text().contains("fix: move b above v"));
    }

    @Test
    void wrongPathsAreErrors(@TempDir Path dir) throws IOException {
        Path empty = Files.createDirectories(dir.resolve("empty"));
        RowdietException missing =
                assertThrows(RowdietException.class, () -> analyze(empty.resolve("missing")));
        assertTrue(missing.getMessage().startsWith("not a directory: "), missing.getMessage());
        RowdietException noFiles = assertThrows(RowdietException.class, () -> analyze(empty));
        assertTrue(noFiles.getMessage().startsWith("no .sql files in "), noFiles.getMessage());
        RowdietException second =
                assertThrows(RowdietException.class, () -> analyze(FIXTURES.resolve("optimal"), empty));
        assertEquals("no .sql files in " + empty, second.getMessage());
        RowdietException noDirs = assertThrows(RowdietException.class, () -> analyze(new Path[0]));
        assertEquals("no migration directory is given", noDirs.getMessage());
    }

    @Test
    void anErrorOfTheModuleBecomesAnException() {
        RowdietConfig badSpec = RowdietConfig.defaults().assumeTypes(Map.of("x", "huge"));
        RowdietException e = assertThrows(RowdietException.class, () -> analyze(badSpec, "SELECT 1"));
        assertTrue(e.getMessage().startsWith("rowdiet: "), e.getMessage());
    }
}
