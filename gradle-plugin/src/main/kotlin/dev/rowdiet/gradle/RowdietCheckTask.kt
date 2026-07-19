package dev.rowdiet.gradle

import dev.rowdiet.Baseline
import dev.rowdiet.GateVerdict
import dev.rowdiet.Rowdiet
import dev.rowdiet.RowdietConfig
import dev.rowdiet.TextReport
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

    /** The baseline file when one exists — missing files are simply not a baseline. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val baselineFiles: ConfigurableFileCollection

    /** Base for report-relative source names; not an input because names are location-independent. */
    @get:Internal
    abstract val rootDirectory: DirectoryProperty

    @get:OutputFile
    abstract val reportFile: RegularFileProperty

    @TaskAction
    fun check() {
        val sources = MigrationSources.read(rootDirectory.get().asFile.toPath(), migrationDirs.files)
        val gate = failOver.get()
        val baseline = baselineFiles.files.firstOrNull { it.isFile }?.let { Baseline.read(it.toPath()) }
        val builder = RowdietConfig.builder()
            .failOver(gate.toLong())
            .assumeTypes(assumeTypes.get())
            .parser(parser.get())
        if (baseline != null) {
            builder.baseline(baseline)
        }
        val analysis = Rowdiet.analyzeSources(sources, builder.build())
        val report = reportFile.get().asFile
        report.parentFile.mkdirs()
        report.writeText(analysis.rawJson())
        analysis.gate().ifPresent { outcome ->
            if (outcome.orphaned().isNotEmpty()) {
                logger.warn(
                    "rowdiet: baseline entries without a matching table (renamed or dropped): {} — " +
                        "regenerate via rowdietBaseline",
                    outcome.orphaned().joinToString(", "),
                )
            }
            if (outcome.expired().isNotEmpty()) {
                logger.warn(
                    "rowdiet: expired baseline entries (layout changed, table within the gate): {} — " +
                        "regenerate via rowdietBaseline",
                    outcome.expired().joinToString(", "),
                )
            }
            val ratchets = outcome.count(GateVerdict.RATCHET_OPPORTUNITY)
            if (ratchets > 0) {
                logger.lifecycle(
                    "rowdiet: {} table(s) now beat their baselined allowance — " +
                        "tighten via rowdietBaseline --accept=<table>",
                    ratchets,
                )
            }
        }
        if (analysis.gateExceeded()) {
            logger.error(TextReport.render(analysis))
            val summary = analysis.gate()
                .map(TextReport::failureParts)
                .orElse("avoidable padding above the $gate B/row gate")
            throw VerificationException("rowdiet: $summary — full report: $report")
        }
        logger.info(TextReport.render(analysis))
        val wasteful = analysis.tables().count { !it.ignored() && it.avoidableBytesPerRow() > 0 }
        logger.lifecycle(
            "rowdiet: {} table(s) analyzed, {} with avoidable waste (gate {} B/row{})",
            analysis.tables().size,
            wasteful,
            gate,
            if (baseline == null) "" else ", ${baseline.tables().size} baselined",
        )
    }
}
