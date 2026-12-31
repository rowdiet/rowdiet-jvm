package dev.rowdiet.gradle

import java.io.File
import java.net.URLClassLoader
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class RowdietPluginFunctionalTest {
    @TempDir
    lateinit var projectDir: File

    private val migrations = "src/main/resources/db/migration"
    private val optimal = "CREATE TABLE optimal (id bigint, created_at timestamptz, enabled boolean);"
    private val wasteful = "CREATE TABLE account (enabled boolean, id bigint, priority boolean, created_at timestamptz);"

    private fun write(path: String, content: String) {
        val file = File(projectDir, path)
        file.parentFile.mkdirs()
        file.writeText(content)
    }

    private fun writeProject(rowdietBlock: String, dir: String = ".") {
        write("$dir/settings.gradle.kts", "rootProject.name = \"fixture\"\n")
        write("$dir/build.gradle.kts", "plugins {\n    base\n    id(\"dev.rowdiet.rowdiet\")\n}\n$rowdietBlock\n")
    }

    private fun runner(vararg args: String, environment: Map<String, String> = mapOf(), dir: String = "."): GradleRunner =
        GradleRunner.create()
            .withProjectDir(File(projectDir, dir))
            .withPluginClasspath()
            .withEnvironment(System.getenv() + environment)
            // With file watching, a busy machine tells Gradle too late what a test has just written.
            .withArguments(*args, "--no-watch-fs")

    private fun BuildResult.outcome(): TaskOutcome? = task(":rowdietCheck")?.outcome

    @Test
    fun `fails with the report, and says how to leave out what has run`() {
        writeProject("")
        write("$migrations/V1__init.sql", wasteful)
        val result = runner("rowdietCheck").buildAndFail()
        assertEquals(TaskOutcome.FAILED, result.outcome())
        val expected = """
            |> $migrations/V1__init.sql:1: account wastes about 8 bytes per row
            |      fix: move priority above id
            |
            |  Postgres pads columns to align them, so their order changes the size of the rows (https://rowdiet.dev). Reordering is free until the migration has run in production.
            |  To keep an order, add a comment to the statement: -- rowdiet:ignore <reason>
            |  If these migrations have run in production already, leave them out: rowdiet { after = "1" }
        """.trimMargin()
        assertTrue(result.output.lines().joinToString("\n") { it.trimEnd() }.contains(expected), result.output)
        assertTrue(File(projectDir, "build/reports/rowdiet/rowdiet.json").readText().contains("\"findings\":[{"))
    }

    @Test
    fun `is quiet when nothing has to move`() {
        writeProject("")
        write("$migrations/V1__init.sql", optimal)
        val result = runner("rowdietCheck").build()
        assertEquals(TaskOutcome.SUCCESS, result.outcome())
        assertFalse(result.output.contains("ok: "), result.output)
        assertTrue(File(projectDir, "build/reports/rowdiet/rowdiet.json").readText().contains("\"findings\":[]"))
        val info = runner("rowdietCheck", "--info", "--rerun-tasks").build()
        assertTrue(info.output.contains("ok: 1 new table in 1 migration"), info.output)
    }

    @Test
    fun `after leaves out what has run`() {
        writeProject("rowdiet { after = \"1\" }")
        write("$migrations/V1__init.sql", wasteful)
        assertEquals(TaskOutcome.SUCCESS, runner("rowdietCheck").build().outcome())
        write("$migrations/V2__more.sql", wasteful.replace("account", "payment"))
        val result = runner("rowdietCheck").buildAndFail()
        assertTrue(result.output.contains("V2__more.sql:1: payment wastes about 8 bytes per row"), result.output)
        assertFalse(result.output.contains("account wastes"), result.output)
        assertTrue(result.output.contains("leave them out: rowdiet { after = \"2\" }"), result.output)
        writeProject("rowdiet { after = \"3\" }")
        val pastTheEnd = runner("rowdietCheck").buildAndFail()
        assertTrue(pastTheEnd.output.contains("> rowdiet: nothing to check after 3, the newest migration is 2"))
        assertFalse(File(projectDir, "build/reports/rowdiet/rowdiet.json").exists())
    }

    @Test
    fun `a new start or a new version is a reason to check again`() {
        writeProject("rowdiet { after = \"1\" }")
        write("$migrations/V1__init.sql", wasteful)
        assertEquals(TaskOutcome.SUCCESS, runner("rowdietCheck").build().outcome())
        writeProject("")
        assertEquals(TaskOutcome.FAILED, runner("rowdietCheck").buildAndFail().outcome())
        writeProject("rowdiet { after = \"1\" }")
        assertEquals(TaskOutcome.SUCCESS, runner("rowdietCheck").build().outcome())
        File(projectDir, "$migrations/V1__init.sql").renameTo(File(projectDir, "$migrations/V2__init.sql"))
        assertEquals(TaskOutcome.FAILED, runner("rowdietCheck").buildAndFail().outcome())
    }

    @Test
    fun `a folder can carry the version`() {
        writeProject("rowdiet { after = \"1\" }")
        write("$migrations/1_init/up.sql", wasteful)
        assertEquals(TaskOutcome.SUCCESS, runner("rowdietCheck").build().outcome())
        File(projectDir, "$migrations/1_init").renameTo(File(projectDir, "$migrations/2_init"))
        assertEquals(TaskOutcome.FAILED, runner("rowdietCheck").buildAndFail().outcome())
    }

    @Test
    fun `migrations in subfolders count`() {
        writeProject("")
        write("$migrations/2026/V1__init.sql", optimal)
        assertTrue(runner("rowdietCheck", "--info").build().output.contains("ok: 1 new table in 1 migration"))
        write("$migrations/2027/V2__account.SQL", wasteful)
        val result = runner("rowdietCheck").buildAndFail()
        assertTrue(result.output.contains("> $migrations/2027/V2__account.SQL:1: account wastes"), result.output)
    }

    @Test
    fun `a warning comes with each run`() {
        writeProject("")
        write("$migrations/V1__broken.sql", "CREATE TABLE broken (id bigint,;\n")
        repeat(2) {
            val result = runner("clean", "rowdietCheck", "--configuration-cache", "--build-cache").build()
            assertEquals(TaskOutcome.SUCCESS, result.outcome())
            assertTrue(result.output.contains("$migrations/V1__broken.sql:1: warning: table broken is not checked"))
            assertTrue(result.output.contains("leave them out: rowdiet { after = \"1\" }"), result.output)
        }
        write("$migrations/V1__broken.sql", optimal)
        assertEquals(TaskOutcome.SUCCESS, runner("rowdietCheck").build().outcome())
        assertEquals(TaskOutcome.UP_TO_DATE, runner("rowdietCheck").build().outcome())
    }

    @Test
    fun `another task checks another sequence of versions`() {
        val ledger = """
            rowdiet { after = "1" }
            tasks.register<dev.rowdiet.gradle.RowdietCheckTask>("rowdietCheckLedger") {
                migrationDirs.setFrom("db/ledger")
                after = "0"
            }
        """.trimIndent()
        writeProject(ledger)
        write("$migrations/V1__init.sql", wasteful)
        write("db/ledger/V1__init.sql", optimal)
        val passed = runner("check", "--configuration-cache").build()
        assertEquals(TaskOutcome.SUCCESS, passed.task(":rowdietCheckLedger")?.outcome)
        assertTrue(File(projectDir, "build/reports/rowdiet/rowdietCheckLedger.json").exists())
        write("db/ledger/V1__init.sql", wasteful)
        val failed = runner("check", "--configuration-cache").buildAndFail()
        assertTrue(failed.output.contains("> db/ledger/V1__init.sql:1: account wastes"), failed.output)
        assertTrue(failed.output.contains("leave them out: after = \"1\" in the task rowdietCheckLedger"), failed.output)
    }

    @Test
    fun `assumeTypes teach unknown types`() {
        write("$migrations/V1__init.sql", "CREATE TABLE t (a boolean, v embedding, b boolean, w embedding);")
        writeProject("")
        assertTrue(runner("rowdietCheck").build().output.contains("type embedding is unknown"))
        writeProject("rowdiet { assumeTypes.put(\"embedding\", \"fixed:16:c\") }")
        assertEquals(TaskOutcome.SUCCESS, runner("rowdietCheck").build().outcome())
        writeProject("rowdiet { assumeTypes.put(\"embedding\", \"fixed:16:d\") }")
        assertTrue(runner("rowdietCheck").buildAndFail().output.contains("fix: move b above v"))
    }

    @Test
    fun `check runs rowdietCheck, also in a project without another plugin`() {
        writeProject("")
        write("$migrations/V1__init.sql", wasteful)
        assertEquals(TaskOutcome.FAILED, runner("check").buildAndFail().outcome())
        for (plugins in listOf("id(\"dev.rowdiet.rowdiet\")", "id(\"dev.rowdiet.rowdiet\"); java")) {
            write("build.gradle.kts", "plugins { $plugins }\n")
            assertEquals(TaskOutcome.FAILED, runner("check").buildAndFail().outcome(), plugins)
        }
    }

    @Test
    fun `custom migrationDirs replace the convention`() {
        writeProject("rowdiet { migrationDirs.setFrom(\"db/changes\") }")
        write("db/changes/V1__init.sql", wasteful)
        write("$migrations/V1__init.sql", optimal)
        val result = runner("rowdietCheck").buildAndFail()
        assertTrue(result.output.contains("> db/changes/V1__init.sql:1: account wastes about 8 bytes per row"))
    }

    @Test
    fun `a folder can join a convention that is not there`() {
        writeProject("rowdiet {\n    migrationDirs.from(\"db/changes\")\n    reportFile = file(\"report.json\")\n}")
        write("db/changes/V1__init.sql", optimal)
        assertEquals(TaskOutcome.SUCCESS, runner("rowdietCheck").build().outcome())
        assertTrue(File(projectDir, "report.json").readText().contains("db/changes/V1__init.sql"))
    }

    @Test
    fun `modules name their migrations from the root of the build`() {
        write("settings.gradle.kts", "rootProject.name = \"fixture\"\ninclude(\"app\")\n")
        write("app/build.gradle.kts", "plugins {\n    base\n    id(\"dev.rowdiet.rowdiet\")\n}\n")
        write("app/$migrations/V1__init.sql", wasteful)
        val result = runner("check").buildAndFail()
        assertTrue(result.output.contains("> app/$migrations/V1__init.sql:1: account wastes"), result.output)
    }

    @Test
    fun `reads what only postgres knows`() {
        writeProject("")
        val excluded = "CREATE TABLE booking (a boolean, room bigint, b boolean, during tsrange," +
            " created_at timestamptz, EXCLUDE USING gist (room WITH =, during WITH &&));"
        write("$migrations/V1__booking.sql", excluded)
        assertTrue(runner("rowdietCheck").buildAndFail().output.contains("booking wastes about"))
    }

    @Test
    fun `a mixed-case sql extension is tracked and checked`() {
        writeProject("")
        write("$migrations/V1__init.Sql", wasteful)
        assertEquals(TaskOutcome.FAILED, runner("rowdietCheck").buildAndFail().outcome())
    }

    @Test
    fun `a changed order of migrationDirs re-runs the task`() {
        writeProject("rowdiet { migrationDirs.setFrom(\"a\", \"b\") }")
        write("a/V1__create.sql", "CREATE TABLE t (id bigint NOT NULL);\n")
        write("b/V2__alter.sql", "ALTER TABLE t ADD COLUMN flag boolean;\n")
        assertEquals(TaskOutcome.SUCCESS, runner("rowdietCheck").build().outcome())
        writeProject("rowdiet { migrationDirs.setFrom(\"b\", \"a\") }")
        assertNotEquals(TaskOutcome.UP_TO_DATE, runner("rowdietCheck").build().outcome())
    }

    @Test
    fun `dot-directories are skipped by the fingerprint and by the analysis`() {
        writeProject("")
        write("$migrations/V1__init.sql", optimal)
        write("$migrations/.backup/V9__old.sql", wasteful)
        write("$migrations/.hidden.sql", wasteful)
        assertEquals(TaskOutcome.SUCCESS, runner("rowdietCheck").build().outcome())
        write("$migrations/.backup/V9__old.sql", optimal)
        assertEquals(TaskOutcome.UP_TO_DATE, runner("rowdietCheck").build().outcome())
    }

    @Test
    fun `the default directory may be missing, and the build says so once`() {
        writeProject("")
        val message = "rowdiet: nothing to check, there are no .sql files in "
        assertTrue(runner("rowdietCheck").build().output.contains(message))
        val second = runner("rowdietCheck").build()
        assertEquals(TaskOutcome.UP_TO_DATE, second.outcome())
        assertFalse(second.output.contains(message), second.output)
        write("$migrations/V1__init.sql", wasteful)
        assertEquals(TaskOutcome.FAILED, runner("rowdietCheck").buildAndFail().outcome())
    }

    @Test
    fun `a configured directory without migrations is an error`() {
        writeProject("rowdiet { migrationDirs.setFrom(\"db/migratoin\") }")
        write("db/migration/V1__init.sql", optimal)
        assertTrue(runner("rowdietCheck").buildAndFail().output.contains("> not a directory: "))
        File(projectDir, "db/migratoin").mkdirs()
        assertTrue(runner("rowdietCheck").buildAndFail().output.contains("> no .sql files in "))
        writeProject("rowdiet { migrationDirs.setFrom() }")
        assertTrue(runner("rowdietCheck").buildAndFail().output.contains("> no migration directory is given"))
    }

    @Test
    fun `github actions gets annotations with paths from the checkout`() {
        writeProject("", dir = "services/app")
        write("services/app/$migrations/V1__init.sql", wasteful)
        val environment = mapOf("GITHUB_ACTIONS" to "true", "GITHUB_WORKSPACE" to projectDir.absolutePath)
        val result = runner("rowdietCheck", environment = environment, dir = "services/app").buildAndFail()
        val path = "services/app/$migrations/V1__init.sql"
        val command = "::error file=$path,line=1,title=rowdiet::$path:1: account wastes about 8 bytes per row%0A" +
            "    fix: move priority above id%0A"
        assertEquals(1, result.output.lines().count { it.startsWith(command) }, result.output)
        val outside = runner("rowdietCheck", environment = environment - "GITHUB_ACTIONS", dir = "services/app")
            .buildAndFail()
        assertTrue(outside.output.contains("\n> $migrations/V1__init.sql:1: account wastes"), outside.output)
        assertFalse(outside.output.contains("::error"), outside.output)
    }

    @Test
    fun `the kotlin inside gradle 8 can read the plugin`() {
        val classpath = GradleRunner.create().withPluginClasspath().pluginClasspath
        assertTrue(classpath.none { it.name.startsWith("kotlin-stdlib") }, "$classpath")
        val loader = URLClassLoader(classpath.map { it.toURI().toURL() }.toTypedArray(), javaClass.classLoader)
        val metadata = loader.loadClass("dev.rowdiet.gradle.RowdietExtension").getAnnotation(Metadata::class.java)
        assertEquals(listOf(2, 0), metadata.metadataVersion.take(2))
    }

    @Test
    fun `the configuration cache is reused and the task goes up to date`() {
        writeProject("rowdiet { after = \"0\" }")
        write("$migrations/V1__init.sql", optimal)
        assertEquals(TaskOutcome.SUCCESS, runner("rowdietCheck", "--configuration-cache").build().outcome())
        val second = runner("rowdietCheck", "--configuration-cache").build()
        assertTrue(second.output.contains("Reusing configuration cache."))
        assertEquals(TaskOutcome.UP_TO_DATE, second.outcome())
    }
}
