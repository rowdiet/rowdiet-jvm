package dev.rowdiet.gradle

import dev.rowdiet.Baseline
import dev.rowdiet.Rowdiet
import dev.rowdiet.RowdietConfig
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.options.Option
import org.gradle.work.DisableCachingByDefault

/**
 * Writes the committed freeze-known-debt file. Without options: full rewrite — entries for every
 * non-ignored table still over `failOver`, orphaned and expired entries pruned by construction.
 * With `--accept <table>` (repeatable): surgical — refreshes exactly the named entries against
 * the current analysis, leaving the rest of the file untouched; requires an existing baseline.
 */
@DisableCachingByDefault(because = "writes a reviewed file into the project directory")
abstract class RowdietBaselineTask : DefaultTask() {
    @get:Internal
    abstract val migrationDirs: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val migrationFiles: ConfigurableFileCollection

    @get:Input
    abstract val failOver: Property<Int>

    @get:Input
    abstract val assumeTypes: MapProperty<String, String>

    @get:Input
    abstract val parser: Property<String>

    /** Ordered directory identities: order changes the fold and thus the recorded baseline. */
    @get:Input
    abstract val migrationDirOrder: ListProperty<String>

    @get:Internal
    abstract val rootDirectory: DirectoryProperty

    @get:Input
    @get:Option(
        option = "accept",
        description = "Surgically refresh this table's baseline entry (repeatable) instead of rewriting the file.",
    )
    abstract val accept: ListProperty<String>

    @get:OutputFile
    abstract val baselineFile: RegularFileProperty

    @TaskAction
    fun writeBaseline() {
        val root = rootDirectory.get().asFile.toPath()
        val sources = Rowdiet.collectSources(root, migrationDirs.files.map { it.toPath() })
        val config = RowdietConfig.builder()
            .failOver(failOver.get().toLong())
            .assumeTypes(assumeTypes.get())
            .parser(parser.get())
            .build()
        val analysis = Rowdiet.analyzeSources(sources, config)
        val file = baselineFile.get().asFile
        val accepted = accept.get()
        val baseline = if (accepted.isEmpty()) {
            Baseline.fromAnalysis(analysis, failOver.get().toLong())
        } else {
            check(file.isFile) { "cannot --accept without an existing baseline file: $file" }
            Baseline.read(file.toPath()).accept(analysis, accepted)
        }
        baseline.write(file.toPath())
        if (accepted.isEmpty()) {
            logger.lifecycle(
                "rowdiet: baseline rewritten — {} table(s) over the {} B/row gate recorded in {}",
                baseline.tables().size,
                failOver.get(),
                file,
            )
        } else {
            logger.lifecycle(
                "rowdiet: baseline entries accepted for {} — now {} entrie(s) in {}",
                accepted.joinToString(", "),
                baseline.tables().size,
                file,
            )
        }
    }
}
