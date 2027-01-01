package dev.rowdiet.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Real Gradle builds of fixture projects that apply the plugin. */
class RowdietPluginFunctionalTest {
    private static final String MIGRATIONS = "src/main/resources/db/migration";
    private static final String OPTIMAL_SQL =
            "CREATE TABLE optimal (id bigint, created_at timestamptz, enabled boolean);\n";
    private static final String WASTEFUL_SQL =
            "CREATE TABLE account (enabled boolean, id bigint, priority boolean, created_at timestamptz);\n";
    private static final String FIXED_SQL =
            "CREATE TABLE account (enabled boolean, priority boolean, id bigint, created_at timestamptz);\n";
    private static final String PLUGINS = "plugins {\n    base\n    id(\"dev.rowdiet.rowdiet\")\n}\n";

    @TempDir
    Path projectDir;

    private void writeProject(String rowdietBlock) throws IOException {
        write("settings.gradle.kts", "rootProject.name = \"fixture\"\n");
        write("build.gradle.kts", PLUGINS + rowdietBlock + "\n");
    }

    private void writeMigration(String name, String sql) throws IOException {
        write(MIGRATIONS + "/" + name, sql);
    }

    private void write(String path, String content) throws IOException {
        Path file = projectDir.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private String migration(String name) throws IOException {
        return Files.readString(projectDir.resolve(MIGRATIONS).resolve(name));
    }

    private void moveMigration(String from, String to) throws IOException {
        Path migrations = projectDir.resolve(MIGRATIONS);
        Files.move(migrations.resolve(from), migrations.resolve(to));
    }

    private Path report(String name) {
        return projectDir.resolve("build/reports/rowdiet/" + name);
    }

    private GradleRunner gradle(String... arguments) {
        return gradle(projectDir, Map.of(), arguments);
    }

    private static GradleRunner gradle(Path dir, Map<String, String> environment, String... arguments) {
        Map<String, String> variables = new HashMap<>(System.getenv());
        variables.putAll(environment);
        List<String> command = new ArrayList<>(List.of(arguments));
        // With file watching, a busy machine tells Gradle too late what a test has just written.
        command.add("--no-watch-fs");
        return GradleRunner.create()
                .withProjectDir(dir.toFile())
                .withPluginClasspath()
                .withEnvironment(variables)
                .withArguments(command);
    }

    private static TaskOutcome outcome(BuildResult result) {
        return result.task(":rowdietCheck").getOutcome();
    }

    @Test
    void failsWithTheReport() throws IOException {
        writeProject("");
        writeMigration("V1__init.sql", WASTEFUL_SQL);
        BuildResult result = gradle("rowdietCheck").buildAndFail();
        assertEquals(TaskOutcome.FAILED, outcome(result));
        String output = result.getOutput().lines().map(String::stripTrailing).collect(Collectors.joining("\n"));
        assertTrue(
                output.contains("> " + MIGRATIONS + "/V1__init.sql:1: account wastes about 8 bytes per row\n"
                        + "      fix: move priority above id\n\n"
                        + "  Postgres pads columns to align them, so their order changes the size of the rows"
                        + " (https://rowdiet.dev). Reordering is free until the migration has run in production.\n"
                        + "  To keep an order, add a comment to the statement: -- rowdiet:ignore <reason>\n"
                        + "  If these migrations have run in production already, leave them out:"
                        + " rowdiet { after = \"1\" }\n"
                        + "  If none of the checked migrations has run in production, let rowdiet make the edits:"
                        + " ./gradlew :rowdietCheck --fix-after=none\n"),
                output);
        assertTrue(Files.readString(report("rowdiet.json")).contains("\"findings\":[{"));
    }

    @Test
    void isQuietWhenNothingHasToMove() throws IOException {
        writeProject("");
        writeMigration("V1__init.sql", OPTIMAL_SQL);
        BuildResult result = gradle("rowdietCheck").build();
        assertEquals(TaskOutcome.SUCCESS, outcome(result));
        assertFalse(result.getOutput().contains("ok: "), result.getOutput());
        assertTrue(Files.readString(report("rowdiet.json")).contains("\"findings\":[]"));
        BuildResult info = gradle("rowdietCheck", "--info", "--rerun-tasks").build();
        assertTrue(info.getOutput().contains("ok: 1 new table in 1 migration"), info.getOutput());
    }

    @Test
    void afterLeavesOutWhatHasRun() throws IOException {
        writeProject("rowdiet { after = \"1\" }");
        writeMigration("V1__init.sql", WASTEFUL_SQL);
        assertEquals(TaskOutcome.SUCCESS, outcome(gradle("rowdietCheck").build()));
        writeMigration("V2__more.sql", WASTEFUL_SQL.replace("account", "payment"));
        String output = gradle("rowdietCheck").buildAndFail().getOutput();
        assertTrue(output.contains("V2__more.sql:1: payment wastes about 8 bytes per row"), output);
        assertFalse(output.contains("account wastes"), output);
        assertTrue(output.contains("leave them out: rowdiet { after = \"2\" }"), output);
        writeProject("rowdiet { after = \"3\" }");
        String pastTheEnd = gradle("rowdietCheck").buildAndFail().getOutput();
        assertTrue(
                pastTheEnd.contains("> rowdiet: nothing to check after 3, the newest migration is 2"), pastTheEnd);
        assertFalse(Files.exists(report("rowdiet.json")));
    }

    @Test
    void aNewStartOrANewVersionIsAReasonToCheckAgain() throws IOException {
        writeProject("rowdiet { after = \"1\" }");
        writeMigration("V1__init.sql", WASTEFUL_SQL);
        assertEquals(TaskOutcome.SUCCESS, outcome(gradle("rowdietCheck").build()));
        writeProject("");
        assertEquals(TaskOutcome.FAILED, outcome(gradle("rowdietCheck").buildAndFail()));
        writeProject("rowdiet { after = \"1\" }");
        assertEquals(TaskOutcome.SUCCESS, outcome(gradle("rowdietCheck").build()));
        moveMigration("V1__init.sql", "V2__init.sql");
        assertEquals(TaskOutcome.FAILED, outcome(gradle("rowdietCheck").buildAndFail()));
    }

    @Test
    void aFolderCanCarryTheVersion() throws IOException {
        writeProject("rowdiet { after = \"1\" }");
        writeMigration("1_init/up.sql", WASTEFUL_SQL);
        assertEquals(TaskOutcome.SUCCESS, outcome(gradle("rowdietCheck").build()));
        moveMigration("1_init", "2_init");
        assertEquals(TaskOutcome.FAILED, outcome(gradle("rowdietCheck").buildAndFail()));
    }

    @Test
    void migrationsInSubfoldersCount() throws IOException {
        writeProject("");
        writeMigration("2026/V1__init.sql", OPTIMAL_SQL);
        String passed = gradle("rowdietCheck", "--info").build().getOutput();
        assertTrue(passed.contains("ok: 1 new table in 1 migration"), passed);
        writeMigration("2027/V2__account.SQL", WASTEFUL_SQL);
        String failed = gradle("rowdietCheck").buildAndFail().getOutput();
        assertTrue(failed.contains("> " + MIGRATIONS + "/2027/V2__account.SQL:1: account wastes"), failed);
    }

    @Test
    void aWarningComesWithEachRun() throws IOException {
        writeProject("");
        writeMigration("V1__broken.sql", "CREATE TABLE broken (id bigint,;\n");
        for (int run = 1; run <= 2; run++) {
            BuildResult result = gradle("clean", "rowdietCheck", "--configuration-cache", "--build-cache").build();
            assertEquals(TaskOutcome.SUCCESS, outcome(result), "run " + run);
            String output = result.getOutput();
            assertTrue(
                    output.contains(MIGRATIONS + "/V1__broken.sql:1: warning: table broken is not checked"), output);
            assertTrue(output.contains("leave them out: rowdiet { after = \"1\" }"), output);
        }
        BuildResult inActions = gradle(projectDir, Map.of("GITHUB_ACTIONS", "true"), "rowdietCheck").build();
        assertEquals(TaskOutcome.SUCCESS, outcome(inActions), "without clean");
        String log = inActions.getOutput();
        assertEquals(1, log.lines().filter(line -> line.contains("table broken is not checked")).count(), log);
        writeMigration("V1__broken.sql", OPTIMAL_SQL);
        assertEquals(TaskOutcome.SUCCESS, outcome(gradle("rowdietCheck").build()));
        assertEquals(TaskOutcome.UP_TO_DATE, outcome(gradle("rowdietCheck").build()));
    }

    @Test
    void anotherTaskChecksAnotherSequenceOfVersions() throws IOException {
        writeProject("rowdiet { after = \"1\" }\n"
                + "tasks.register<dev.rowdiet.gradle.RowdietCheckTask>(\"rowdietCheckLedger\") {\n"
                + "    migrationDirs.setFrom(\"db/ledger\")\n"
                + "    after = \"0\"\n"
                + "}");
        writeMigration("V1__init.sql", WASTEFUL_SQL);
        write("db/ledger/V1__init.sql", OPTIMAL_SQL);
        BuildResult passed = gradle("check", "--configuration-cache").build();
        assertEquals(TaskOutcome.SUCCESS, passed.task(":rowdietCheckLedger").getOutcome());
        assertTrue(Files.exists(report("rowdietCheckLedger.json")));
        write("db/ledger/V1__init.sql", WASTEFUL_SQL);
        String failed = gradle("check", "--configuration-cache").buildAndFail().getOutput();
        assertTrue(failed.contains("> db/ledger/V1__init.sql:1: account wastes"), failed);
        assertTrue(failed.contains("leave them out: after = \"1\" in the task rowdietCheckLedger"), failed);
        follow("check", ":rowdietCheckLedger --fix-after=0");
        assertEquals(FIXED_SQL, Files.readString(projectDir.resolve("db/ledger/V1__init.sql")));
        assertEquals(WASTEFUL_SQL, migration("V1__init.sql"));
    }

    @Test
    void assumeTypesTeachUnknownTypes() throws IOException {
        writeMigration("V1__init.sql", "CREATE TABLE t (a boolean, v embedding, b boolean, w embedding);\n");
        writeProject("");
        String unknown = gradle("rowdietCheck").build().getOutput();
        assertTrue(unknown.contains("type embedding is unknown"), unknown);
        writeProject("rowdiet { assumeTypes.put(\"embedding\", \"fixed:16:c\") }");
        assertEquals(TaskOutcome.SUCCESS, outcome(gradle("rowdietCheck").build()));
        writeProject("rowdiet { assumeTypes.put(\"embedding\", \"fixed:16:d\") }");
        String known = gradle("rowdietCheck").buildAndFail().getOutput();
        assertTrue(known.contains("fix: move b above v"), known);
    }

    @Test
    void checkRunsRowdietCheckWithAndWithoutAnotherPlugin() throws IOException {
        writeProject("");
        writeMigration("V1__init.sql", WASTEFUL_SQL);
        assertEquals(TaskOutcome.FAILED, outcome(gradle("check").buildAndFail()));
        for (String plugins : List.of("id(\"dev.rowdiet.rowdiet\")", "id(\"dev.rowdiet.rowdiet\"); java")) {
            write("build.gradle.kts", "plugins { " + plugins + " }\n");
            assertEquals(TaskOutcome.FAILED, outcome(gradle("check").buildAndFail()), plugins);
        }
    }

    @Test
    void customMigrationDirsReplaceTheConvention() throws IOException {
        writeProject("rowdiet { migrationDirs.setFrom(\"db/changes\") }");
        write("db/changes/V1__init.sql", WASTEFUL_SQL);
        writeMigration("V1__init.sql", OPTIMAL_SQL);
        String output = gradle("rowdietCheck").buildAndFail().getOutput();
        assertTrue(output.contains("> db/changes/V1__init.sql:1: account wastes about 8 bytes per row"), output);
    }

    @Test
    void aFolderCanJoinAConventionThatIsNotThere() throws IOException {
        writeProject("rowdiet {\n    migrationDirs.from(\"db/changes\")\n    reportFile = file(\"report.json\")\n}");
        write("db/changes/V1__init.sql", OPTIMAL_SQL);
        assertEquals(TaskOutcome.SUCCESS, outcome(gradle("rowdietCheck").build()));
        assertTrue(Files.readString(projectDir.resolve("report.json")).contains("db/changes/V1__init.sql"));
    }

    @Test
    void modulesNameTheirMigrationsFromTheRootOfTheBuild() throws IOException {
        write("settings.gradle.kts", "rootProject.name = \"fixture\"\ninclude(\"app\")\n");
        write("app/build.gradle.kts", PLUGINS);
        write("app/" + MIGRATIONS + "/V1__init.sql", WASTEFUL_SQL);
        String output = gradle("check").buildAndFail().getOutput();
        assertTrue(output.contains("> app/" + MIGRATIONS + "/V1__init.sql:1: account wastes"), output);
    }

    @Test
    void aNewOrderOfTheFoldersIsAReasonToCheckAgain() throws IOException {
        writeProject("rowdiet { migrationDirs.setFrom(\"a\", \"b\") }");
        write("a/V1__create.sql", "CREATE TABLE t (id bigint NOT NULL);\n");
        write("b/V2__alter.sql", "ALTER TABLE t ADD COLUMN flag boolean;\n");
        assertEquals(TaskOutcome.SUCCESS, outcome(gradle("rowdietCheck").build()));
        writeProject("rowdiet { migrationDirs.setFrom(\"b\", \"a\") }");
        assertNotEquals(TaskOutcome.UP_TO_DATE, outcome(gradle("rowdietCheck").build()));
    }

    @Test
    void hiddenFilesAreNeitherReadNorWatched() throws IOException {
        writeProject("");
        writeMigration("V1__init.sql", OPTIMAL_SQL);
        writeMigration(".backup/V9__old.sql", WASTEFUL_SQL);
        writeMigration(".hidden.sql", WASTEFUL_SQL);
        assertEquals(TaskOutcome.SUCCESS, outcome(gradle("rowdietCheck").build()));
        writeMigration(".backup/V9__old.sql", OPTIMAL_SQL);
        assertEquals(TaskOutcome.UP_TO_DATE, outcome(gradle("rowdietCheck").build()));
    }

    @Test
    void theDefaultFolderMayBeMissingAndTheBuildSaysSoOnce() throws IOException {
        writeProject("");
        String message = "rowdiet: nothing to check, there are no .sql files in ";
        String first = gradle("rowdietCheck").build().getOutput();
        assertTrue(first.contains(message), first);
        BuildResult second = gradle("rowdietCheck").build();
        assertEquals(TaskOutcome.UP_TO_DATE, outcome(second));
        assertFalse(second.getOutput().contains(message), second.getOutput());
        writeMigration("V1__init.sql", WASTEFUL_SQL);
        assertEquals(TaskOutcome.FAILED, outcome(gradle("rowdietCheck").buildAndFail()));
    }

    @Test
    void aConfiguredFolderWithoutMigrationsIsAnError() throws IOException {
        writeProject("rowdiet { migrationDirs.setFrom(\"db/migratoin\") }");
        write("db/migration/V1__init.sql", OPTIMAL_SQL);
        String missing = gradle("rowdietCheck").buildAndFail().getOutput();
        assertTrue(missing.contains("> not a directory: "), missing);
        Files.createDirectories(projectDir.resolve("db/migratoin"));
        String empty = gradle("rowdietCheck").buildAndFail().getOutput();
        assertTrue(empty.contains("> no .sql files in "), empty);
        writeProject("rowdiet { migrationDirs.setFrom() }");
        String none = gradle("rowdietCheck").buildAndFail().getOutput();
        assertTrue(none.contains("> no migration directory is given"), none);
    }

    @Test
    void githubActionsGetsAnnotationsWithPathsFromTheCheckout() throws IOException {
        Path app = projectDir.resolve("services/app");
        write("services/app/settings.gradle.kts", "rootProject.name = \"fixture\"\n");
        write("services/app/build.gradle.kts", PLUGINS);
        String path = "services/app/" + MIGRATIONS + "/V1__init.sql";
        write(path, WASTEFUL_SQL);
        String checkout = projectDir.toString();
        String inside = gradle(app, Map.of("GITHUB_ACTIONS", "true", "GITHUB_WORKSPACE", checkout), "rowdietCheck")
                .buildAndFail().getOutput();
        String command = "::error file=" + path + ",line=1,title=rowdiet::" + path
                + ":1: account wastes about 8 bytes per row%0A    fix: move priority above id%0A";
        assertEquals(1, inside.lines().filter(line -> line.startsWith(command)).count(), inside);
        String outside = gradle(app, Map.of("GITHUB_WORKSPACE", checkout), "rowdietCheck")
                .buildAndFail().getOutput();
        assertTrue(outside.contains("\n> " + MIGRATIONS + "/V1__init.sql:1: account wastes"), outside);
        assertFalse(outside.contains("::error"), outside);
    }

    @Test
    void theConfigurationCacheIsReusedAndTheTaskGoesUpToDate() throws IOException {
        writeProject("rowdiet { after = \"0\" }");
        writeMigration("V1__init.sql", OPTIMAL_SQL);
        assertEquals(TaskOutcome.SUCCESS, outcome(gradle("rowdietCheck", "--configuration-cache").build()));
        BuildResult second = gradle("rowdietCheck", "--configuration-cache").build();
        assertTrue(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
        assertEquals(TaskOutcome.UP_TO_DATE, outcome(second));
    }

    private static void assertNames(String command, String failed) {
        assertTrue(failed.contains(", let rowdiet make the edits: ./gradlew " + command + "\n"), failed);
    }

    /** The report of a check names this command, and it works as it stands. */
    private void follow(String check, String command) {
        assertNames(command, gradle(check).buildAndFail().getOutput());
        gradle(command.split(" ")).build();
    }

    /** Git brings an old file back, and then the task has to run again. */
    @Test
    void theCommandInTheReportMakesTheEdits() throws IOException {
        writeProject("rowdiet { after = \"1\" }");
        writeMigration("V1__init.sql", WASTEFUL_SQL);
        writeMigration("V2__fine.sql", "SELECT 1;\n");
        writeMigration("V3__more.sql", WASTEFUL_SQL);
        assertNames(":rowdietCheck --fix-after=2", gradle("rowdietCheck").buildAndFail().getOutput());
        for (String cache : List.of("Configuration cache entry stored.", "Reusing configuration cache.")) {
            String output = gradle(":rowdietCheck", "--fix-after=2", "--configuration-cache").build().getOutput();
            assertTrue(output.contains(cache), output);
            assertTrue(
                    output.contains("fixed " + MIGRATIONS + "/V3__more.sql:1: move priority above id\n"
                            + "Code in other places that uses these columns by position"),
                    output);
            assertTrue(output.contains("\nok: 1 new table in 2 migrations after 1\n"), output);
            assertEquals(FIXED_SQL, migration("V3__more.sql"));
            writeMigration("V3__more.sql", WASTEFUL_SQL);
        }
        assertEquals(WASTEFUL_SQL, migration("V1__init.sql"));
        String late = gradle("rowdietCheck", "--fix-after", "3", "--configuration-cache").buildAndFail().getOutput();
        assertTrue(late.contains("> " + MIGRATIONS + "/V3__more.sql:1: account wastes"), late);
        assertTrue(late.contains("  The migrations up to 3 and files without a version count as run"), late);
        assertTrue(late.contains("  If they have run in production, leave them out of the check, too: "
                + "rowdiet { after = \"3\" }\n"), late);
        assertEquals(WASTEFUL_SQL, migration("V3__more.sql"));
    }

    @Test
    void theEditsAreForOneModuleAtATime() throws IOException {
        writeProject("");
        write("settings.gradle.kts", "rootProject.name = \"fixture\"\ninclude(\"services:app\")\n");
        write("services/app/build.gradle.kts", PLUGINS);
        writeMigration("V1__init.sql", WASTEFUL_SQL);
        write("services/app/" + MIGRATIONS + "/V1__init.sql", WASTEFUL_SQL);
        Path app = projectDir.resolve("services/app/" + MIGRATIONS + "/V1__init.sql");
        for (String tasks : List.of("rowdietCheck", ":rowdietCheck rowdietCheck")) {
            String refused = gradle((tasks + " --fix-after=none --continue").split(" ")).buildAndFail().getOutput();
            for (String task : List.of(":rowdietCheck", ":services:app:rowdietCheck")) {
                assertTrue(refused.contains("> rowdiet: each check has its own versions, so name one for the edits, "
                        + "for example: ./gradlew " + task + " --fix-after=VERSION\n"), refused);
            }
        }
        assertEquals(List.of(WASTEFUL_SQL, WASTEFUL_SQL), List.of(migration("V1__init.sql"), Files.readString(app)));
        follow("services:app:check", ":services:app:rowdietCheck --fix-after=none");
        assertEquals(List.of(WASTEFUL_SQL, FIXED_SQL), List.of(migration("V1__init.sql"), Files.readString(app)));
        // The name alone gives the option to both tasks, and only one of them also has its path in front of it.
        String both = " --fix-after=none rowdietCheck --fix-after=none";
        Files.writeString(app, WASTEFUL_SQL);
        gradle((":rowdietCheck" + both).split(" ")).buildAndFail();
        assertEquals(List.of(FIXED_SQL, WASTEFUL_SQL), List.of(migration("V1__init.sql"), Files.readString(app)));
        writeMigration("V1__init.sql", WASTEFUL_SQL);
        String isolated = " -Dorg.gradle.unsafe.isolated-projects=true";
        gradle(("services:app:rowdietCheck --rerun" + both + isolated).split(" ")).buildAndFail();
        assertEquals(List.of(WASTEFUL_SQL, FIXED_SQL), List.of(migration("V1__init.sql"), Files.readString(app)));
    }

    /** With {@code -p} the user can stand in the folder of another build. */
    @Test
    void theCommandStartsTheSameBuild() throws IOException {
        write("shop/settings.gradle.kts", "includeBuild(\"../bank\")\n");
        write("bank/settings.gradle.kts", "rootProject.name = \"bank\"\n");
        write("bank/build.gradle.kts", PLUGINS);
        write("bank/" + MIGRATIONS + "/V1__init.sql", WASTEFUL_SQL);
        Path shop = projectDir.resolve("shop");
        String command = ":bank:rowdietCheck --fix-after=none";
        String folder = "-Duser.dir=" + projectDir.toRealPath();
        String script = "-Dorg.gradle.appname=gradlew";
        assertNames("-p shop " + command,
                gradle(shop, Map.of(), ":bank:check", folder, script).buildAndFail().getOutput());
        // The folder of an IDE is not the one in which the user types.
        assertNames(command, gradle(shop, Map.of(), ":bank:check", folder).buildAndFail().getOutput());
        gradle(shop, Map.of(), command.split(" ")).build();
        assertEquals(FIXED_SQL, Files.readString(projectDir.resolve("bank/" + MIGRATIONS + "/V1__init.sql")));
    }

    @Test
    void aBuildScriptCannotAskForTheEdits() throws IOException {
        String setting = "tasks.rowdietCheck { fixAfter = \"none\" }\n";
        writeProject(setting);
        writeMigration("V1__init.sql", WASTEFUL_SQL);
        for (String words : List.of("check", ":rowdietCheck --rerun")) {
            String refused = gradle(words.split(" ")).buildAndFail().getOutput();
            assertTrue(refused.contains("for example: ./gradlew :rowdietCheck --fix-after=VERSION"), refused);
        }
        assertEquals(WASTEFUL_SQL, migration("V1__init.sql"));
        // Both paths end in app:rowdietCheck.
        write("settings.gradle.kts", "include(\"app\", \"services:app\")\n");
        List<Path> migrations = new ArrayList<>();
        for (String module : List.of("app/", "services/app/")) {
            write(module + "build.gradle.kts", PLUGINS + setting);
            write(module + MIGRATIONS + "/V1__init.sql", WASTEFUL_SQL);
            migrations.add(projectDir.resolve(module + MIGRATIONS + "/V1__init.sql"));
        }
        gradle("app:rowdietCheck", "--fix-after=none", "check", "--continue").buildAndFail();
        assertEquals(FIXED_SQL, Files.readString(migrations.get(0)));
        assertEquals(WASTEFUL_SQL, Files.readString(migrations.get(1)));
    }

    @Test
    void theCheckAfterTheEditsIsLikeAnyOther() throws IOException {
        writeProject("rowdiet { assumeTypes.put(\"embedding\", \"fixed:16:d\") }");
        String byPosition = WASTEFUL_SQL + "INSERT INTO account VALUES (true, 1, true, now());\n";
        writeMigration("V1__init.sql", byPosition);
        writeMigration("V2__more.sql", "CREATE TABLE t (a boolean, v embedding, b boolean, w embedding);\n");
        String output = gradle(projectDir, Map.of("GITHUB_ACTIONS", "true"), "rowdietCheck", "--fix-after=none")
                .buildAndFail().getOutput();
        assertTrue(output.contains("fixed " + MIGRATIONS + "/V2__more.sql:1: "), output);
        assertTrue(output.contains("> " + MIGRATIONS + "/V1__init.sql:1: account wastes"), output);
        assertTrue(output.contains("  What is left needs an edit by hand: something uses the columns by "), output);
        assertTrue(output.contains("::error file=" + MIGRATIONS + "/V1__init.sql,line=1,"), output);
        assertTrue(Files.readString(report("rowdiet.json")).contains("\"findings\":[{"));
        assertEquals(byPosition, migration("V1__init.sql"));
        assertEquals("CREATE TABLE t (a boolean, b boolean, v embedding, w embedding);\n", migration("V2__more.sql"));
    }

    /**
     * The plugin compiles against a newer Gradle, so only this test notices a call that 8.8 does not have.
     * Gradle 8.8 runs on Java 22 or older.
     */
    @Test
    void theOldestGradleInTheReadmeRunsTheCheck() throws IOException {
        writeProject("");
        writeMigration("V1__init.sql", WASTEFUL_SQL);
        BuildResult result = gradle("check", "--configuration-cache").withGradleVersion("8.8").buildAndFail();
        assertTrue(result.getOutput().contains("account wastes about 8 bytes per row"), result.getOutput());
        gradle("rowdietCheck", "--fix-after=none", "--configuration-cache").withGradleVersion("8.8").build();
        assertEquals(FIXED_SQL, migration("V1__init.sql"));
    }
}
