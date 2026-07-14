package dev.rowdiet.gradle

import java.io.File
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class RowdietPluginFunctionalTest {
    @TempDir
    lateinit var projectDir: File

    private val optimalSql = """
        CREATE TABLE optimal_layout (
            id bigint NOT NULL,
            created_at timestamptz NOT NULL,
            enabled boolean NOT NULL
        );
    """.trimIndent()

    private val wastefulSql = """
        CREATE TABLE wasteful_layout (
            enabled boolean,
            id bigint NOT NULL,
            priority boolean,
            created_at timestamptz
        );
    """.trimIndent()

    private val unknownTypeSql = """
        CREATE TABLE embeddings (
            embedding vector(768) NOT NULL,
            id bigint NOT NULL
        );
    """.trimIndent()

    private fun write(path: String, content: String) {
        val file = File(projectDir, path)
        file.parentFile.mkdirs()
        file.writeText(content)
    }

    private fun writeProject(rowdietBlock: String) {
        write("settings.gradle.kts", "rootProject.name = \"fixture\"\n")
        write(
            "build.gradle.kts",
            """
            plugins {
                base
                id("dev.rowdiet.rowdiet")
            }
            $rowdietBlock
            """.trimIndent() + "\n",
        )
    }

    private fun runner(vararg args: String): GradleRunner = GradleRunner.create()
        .withProjectDir(projectDir)
        .withPluginClasspath()
        .withArguments(*args)

    @Test
    fun `passes on optimal migrations and writes the report`() {
        writeProject("")
        write("src/main/resources/db/migration/V1__init.sql", optimalSql)
        val result = runner("rowdietCheck").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":rowdietCheck")?.outcome)
        assertTrue(result.output.contains("rowdiet: 1 table(s) analyzed, 0 with avoidable waste (gate 0 B/row)"))
        val report = File(projectDir, "build/reports/rowdiet/rowdiet.json")
        assertTrue(report.exists())
        assertTrue(report.readText().contains("\"gate_exceeded\":false"))
    }

    @Test
    fun `fails the build on wasteful migrations with a readable report`() {
        writeProject("")
        write("src/main/resources/db/migration/V1__init.sql", wastefulSql)
        val result = runner("rowdietCheck").buildAndFail()
        assertEquals(TaskOutcome.FAILED, result.task(":rowdietCheck")?.outcome)
        assertTrue(result.output.contains("■ wasteful_layout (src/main/resources/db/migration/V1__init.sql:1)"))
        assertTrue(result.output.contains("8 B/row avoidable"))
        assertTrue(result.output.contains("order    : id, created_at, enabled, priority"))
        assertTrue(result.output.contains("rowdiet: 1 table(s) above the failOver 0 B/row gate"))
    }

    @Test
    fun `failOver threshold is respected`() {
        writeProject("rowdiet { failOver = 8 }")
        write("src/main/resources/db/migration/V1__init.sql", wastefulSql)
        val passing = runner("rowdietCheck").build()
        assertEquals(TaskOutcome.SUCCESS, passing.task(":rowdietCheck")?.outcome)
        writeProject("rowdiet { failOver = 7 }")
        val failing = runner("rowdietCheck").buildAndFail()
        assertTrue(failing.output.contains("rowdiet: 1 table(s) above the failOver 7 B/row gate"))
    }

    @Test
    fun `assumeTypes teach unknown column types`() {
        writeProject("rowdiet { assumeTypes.put(\"vector\", \"fixed:16:d\") }")
        write("src/main/resources/db/migration/V1__init.sql", unknownTypeSql)
        val taught = runner("rowdietCheck").build()
        assertEquals(TaskOutcome.SUCCESS, taught.task(":rowdietCheck")?.outcome)
        assertTrue(File(projectDir, "build/reports/rowdiet/rowdiet.json").readText().contains("\"tier\":\"exact\""))
        writeProject("")
        val untaught = runner("rowdietCheck").buildAndFail()
        assertEquals(TaskOutcome.FAILED, untaught.task(":rowdietCheck")?.outcome)
        assertTrue(File(projectDir, "build/reports/rowdiet/rowdiet.json").readText().contains("\"tier\":\"estimate\""))
    }

    @Test
    fun `check lifecycle task runs rowdietCheck`() {
        writeProject("")
        write("src/main/resources/db/migration/V1__init.sql", wastefulSql)
        val result = runner("check").buildAndFail()
        assertEquals(TaskOutcome.FAILED, result.task(":rowdietCheck")?.outcome)
    }

    @Test
    fun `custom migrationDirs replace the convention`() {
        writeProject("rowdiet { migrationDirs.setFrom(\"db/changes\") }")
        write("db/changes/V1__init.sql", wastefulSql)
        write("src/main/resources/db/migration/V1__init.sql", optimalSql)
        val result = runner("rowdietCheck").buildAndFail()
        assertTrue(result.output.contains("■ wasteful_layout (db/changes/V1__init.sql:1)"))
    }

    @Test
    fun `pg-exact backend is selectable and parses what sqlparser skips`() {
        writeProject("rowdiet { parser = \"pg-exact\" }")
        write(
            "src/main/resources/db/migration/V1__booking.sql",
            "CREATE TABLE booking (room int NOT NULL, during tsrange NOT NULL,"
                + " EXCLUDE USING gist (room WITH =, during WITH &&));\n",
        )
        val result = runner("rowdietCheck").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":rowdietCheck")?.outcome)
        assertTrue(result.output.contains("rowdiet: 1 table(s) analyzed, 0 with avoidable waste"))
        val report = File(projectDir, "build/reports/rowdiet/rowdiet.json").readText()
        assertTrue(report.contains("\"parser\":\"pg-exact\""))
        assertTrue(report.contains("\"booking\""))
    }

    @Test
    fun `no sql files anywhere skips the task`() {
        writeProject("")
        val result = runner("rowdietCheck").build()
        assertEquals(TaskOutcome.NO_SOURCE, result.task(":rowdietCheck")?.outcome)
    }

    @Test
    fun `configuration cache is reused and the task goes up to date`() {
        writeProject("")
        write("src/main/resources/db/migration/V1__init.sql", optimalSql)
        val first = runner("rowdietCheck", "--configuration-cache").build()
        assertEquals(TaskOutcome.SUCCESS, first.task(":rowdietCheck")?.outcome)
        val second = runner("rowdietCheck", "--configuration-cache").build()
        assertTrue(second.output.contains("Reusing configuration cache."))
        assertEquals(TaskOutcome.UP_TO_DATE, second.task(":rowdietCheck")?.outcome)
    }
}
