package dev.rowdiet.gradle

import dev.rowdiet.Rowdiet
import dev.rowdiet.RowdietConfig
import dev.rowdiet.SqlSource
import dev.rowdiet.TextReport
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.SkipWhenEmpty
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.VerificationException

/**
 * Lints migration DDL for avoidable alignment padding with the embedded rowdiet module and fails
 * the build when the gate is exceeded. Runs in-process: no native binaries, no database.
 */
@CacheableTask
abstract class RowdietCheckTask : DefaultTask() {
    /** The directories to analyze, in order; missing ones are skipped. */
    @get:Internal
    abstract val migrationDirs: ConfigurableFileCollection

    /** The `*.sql` file view of [migrationDirs] that drives up-to-date checks and skipping. */
    @get:InputFiles
    @get:SkipWhenEmpty
    @get:IgnoreEmptyDirectories
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val migrationFiles: ConfigurableFileCollection

    @get:Input
    abstract val failOver: Property<Int>

    @get:Input
    abstract val assumeTypes: MapProperty<String, String>

    @get:Input
    abstract val parser: Property<String>

    /** Base for report-relative source names; not an input because names are location-independent. */
    @get:Internal
    abstract val rootDirectory: DirectoryProperty

    @get:OutputFile
    abstract val reportFile: RegularFileProperty

    @TaskAction
    fun check() {
        val root = rootDirectory.get().asFile.toPath()
        val sources = migrationDirs.files
            .filter(File::isDirectory)
            .flatMap { dir -> Rowdiet.collectSqlFiles(dir.toPath()).map { file -> readSource(root, file) } }
        val gate = failOver.get()
        val config = RowdietConfig.builder()
            .failOver(gate.toLong())
            .assumeTypes(assumeTypes.get())
            .parser(parser.get())
            .build()
        val analysis = Rowdiet.analyzeSources(sources, config)
        val report = reportFile.get().asFile
        report.parentFile.mkdirs()
        report.writeText(analysis.rawJson())
        if (analysis.gateExceeded()) {
            logger.error(TextReport.render(analysis))
            val tripped = analysis.tables().count { !it.ignored() && it.avoidableBytesPerRow() > gate }
            throw VerificationException(
                "rowdiet: $tripped table(s) above the failOver $gate B/row gate — full report: $report"
            )
        }
        logger.info(TextReport.render(analysis))
        val wasteful = analysis.tables().count { !it.ignored() && it.avoidableBytesPerRow() > 0 }
        logger.lifecycle(
            "rowdiet: {} table(s) analyzed, {} with avoidable waste (gate {} B/row)",
            analysis.tables().size,
            wasteful,
            gate,
        )
    }

    private fun readSource(root: Path, file: Path): SqlSource {
        val name = if (file.startsWith(root)) root.relativize(file) else file
        val sql = String(Files.readAllBytes(file), StandardCharsets.UTF_8)
        return SqlSource(name.toString().replace(file.fileSystem.separator, "/"), sql)
    }
}
