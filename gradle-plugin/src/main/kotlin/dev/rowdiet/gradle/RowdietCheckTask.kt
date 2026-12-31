package dev.rowdiet.gradle

import dev.rowdiet.Rowdiet
import dev.rowdiet.RowdietConfig
import dev.rowdiet.internal.GithubActions
import dev.rowdiet.internal.MigrationFiles
import java.io.File
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.FileTree
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.logging.LogLevel
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.provider.ProviderFactory
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.VerificationException
import org.gradle.language.base.plugins.LifecycleBasePlugin
import org.gradle.work.DisableCachingByDefault

/**
 * Fails when a migration puts its columns in a wasteful order, and says which ones to move. Runs in-process: no native
 * binaries, no database. The plugin registers `rowdietCheck`. Register another task of this type for folders that count
 * their versions on their own.
 */
@DisableCachingByDefault(because = "a result from the cache would hide the warnings")
abstract class RowdietCheckTask : DefaultTask() {
    /** The folders to check. Their files form one sequence of versions. */
    @get:Internal
    abstract val migrationDirs: ConfigurableFileCollection

    /** Check only the migrations after this version. */
    @get:Input
    @get:Optional
    abstract val after: Property<String>

    /** Describes unknown column types, as [RowdietExtension.assumeTypes] does. */
    @get:Input
    abstract val assumeTypes: MapProperty<String, String>

    /** Convention: `build/reports/rowdiet/<task name>.json`. */
    @get:OutputFile
    abstract val reportFile: RegularFileProperty

    /** The files that the check reads, so that the task runs again after each change. */
    @get:InputFiles
    @get:IgnoreEmptyDirectories
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val migrationFiles: FileTree = migrationDirs.asFileTree.matching { patterns ->
        patterns.include { it.isDirectory || MigrationFiles.hasSqlExtension(it.name) }
        patterns.exclude("**/.*", "**/.*/**")
    }

    /** Files without a version are read in the order of their folders. */
    @get:Input
    val migrationDirOrder: Provider<List<String>>

    /** Injected so environment reads happen per execution; the daemon's own environment can be stale. */
    @get:Inject
    protected abstract val providerFactory: ProviderFactory

    private val rootDirectory: File = project.rootDir
    private val defaultDirectory: File = RowdietPlugin.defaultDirectory(project).asFile

    init {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        reportFile.convention(project.layout.buildDirectory.file("reports/rowdiet/$name.json"))
        val projectDirectory = project.projectDir
        migrationDirOrder = migrationDirs.elements.map { dirs ->
            dirs.map { it.asFile.relativeToOrSelf(projectDirectory).path }
        }
        outputs.upToDateWhen { !(it as RowdietCheckTask).warned().exists() }
    }

    @TaskAction
    fun check() {
        val report = reportFile.get().asFile
        report.delete()
        warned().delete()
        val dirs = migrationDirs.files.map { it.toPath() }
            .filter { it != defaultDirectory.toPath() || MigrationFiles.areIn(it) }
        if (dirs.isEmpty() && !migrationDirs.isEmpty) {
            logger.warn("rowdiet: nothing to check, there are no .sql files in {}", defaultDirectory)
            return
        }
        val inActions = environment("GITHUB_ACTIONS") == "true"
        val root = rootDirectory.toPath()
        val sources = MigrationFiles.read(
            if (inActions) GithubActions.checkoutRoot(root, environment("GITHUB_WORKSPACE")) else root,
            dirs,
        )
        val builder = RowdietConfig.builder().assumeTypes(assumeTypes.get())
        after.orNull?.let(builder::after)
        val analysis = Rowdiet.analyzeSources(sources, builder.build())
        report.writeText(analysis.rawJson())
        if (inActions) {
            GithubActions.commands(analysis).forEach { logger.quiet(it) }
        }
        val text = analysis.text {
            if (name == RowdietPlugin.TASK_NAME) "rowdiet { after = \"$it\" }" else "after = \"$it\" in the task $name"
        }.trimEnd()
        if (analysis.findings().isNotEmpty()) {
            throw VerificationException(text)
        }
        if (analysis.clean()) {
            logger.info(text)
            return
        }
        warned().createNewFile()
        logger.log(if (inActions) LogLevel.INFO else LogLevel.WARN, text)
    }

    /** Exists after a run with warnings. Such a run is not up to date, so the warnings stay visible. */
    private fun warned() = File(temporaryDir, "warned")

    private fun environment(name: String): String? = providerFactory.environmentVariable(name).orNull
}
