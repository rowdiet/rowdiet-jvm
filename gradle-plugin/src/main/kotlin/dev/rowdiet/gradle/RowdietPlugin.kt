package dev.rowdiet.gradle

import dev.rowdiet.Rowdiet
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.language.base.plugins.LifecycleBasePlugin

/** Registers the `rowdiet` extension and the `rowdietCheck` task, wired into `check` when present. */
class RowdietPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val extension = project.extensions.create("rowdiet", RowdietExtension::class.java)
        extension.migrationDirs.convention(project.layout.projectDirectory.dir("src/main/resources/db/migration"))
        extension.failOver.convention(0)
        extension.reportFile.convention(project.layout.buildDirectory.file("reports/rowdiet/rowdiet.json"))
        extension.parser.convention("sqlparser")
        extension.baselineFile.convention(project.layout.projectDirectory.file("rowdiet-baseline.json"))
        extension.githubOutput.convention("auto")
        extension.failOnDegraded.convention(false)
        // Filter with the engine's own predicate so the fingerprinted set is exactly the set that
        // gets analyzed: a case-sensitive "**/*.sql" glob would leave mixed-case names like
        // V1__x.Sql analyzed but untracked, so a wasteful edit could stay UP-TO-DATE or NO-SOURCE
        // and pass silently.
        val migrationFilesView = extension.migrationDirs.asFileTree.matching { patterns ->
            // Gradle skips everything below a folder that does not match.
            patterns.include { element -> element.isDirectory || Rowdiet.isMigrationFileName(element.name) }
            // Skip dot-prefixed entries so the fingerprint matches the engine's walk (which skips
            // .git, .backup/, .hidden.sql). Excludes stop descent into dot-directories too.
            patterns.exclude("**/.*", "**/.*/**")
        }
        // migrationDirs order is significant (later DDL folds onto earlier), so the ordered set of
        // directory identities is an input; without it a pure reorder would stay UP-TO-DATE. The
        // root path is hoisted out of the provider lambda so it captures a String, not the Project
        // (which the configuration cache cannot serialize).
        val rootPath = project.layout.projectDirectory.asFile.absolutePath
        val migrationDirOrder = extension.migrationDirs.elements.map { locations ->
            locations.map { location ->
                val path = location.asFile.absolutePath
                if (path.startsWith(rootPath + java.io.File.separator)) path.substring(rootPath.length + 1) else path
            }
        }
        val rowdietCheck = project.tasks.register("rowdietCheck", RowdietCheckTask::class.java) { task ->
            task.description = "Checks migration DDL for avoidable alignment padding (rowdiet)."
            task.group = LifecycleBasePlugin.VERIFICATION_GROUP
            task.migrationDirs.from(extension.migrationDirs)
            task.migrationFiles.from(migrationFilesView)
            task.migrationDirOrder.set(migrationDirOrder)
            task.failOver.set(extension.failOver)
            task.assumeTypes.set(extension.assumeTypes)
            task.parser.set(extension.parser)
            task.baselineFiles.from(extension.baselineFile)
            task.githubOutput.set(extension.githubOutput)
            task.failOnDegraded.set(extension.failOnDegraded)
            task.rootDirectory.set(project.layout.projectDirectory)
            task.reportFile.set(extension.reportFile)
        }
        project.tasks.register("rowdietBaseline", RowdietBaselineTask::class.java) { task ->
            task.description = "Writes the rowdiet freeze-known-debt baseline (full rewrite, or --accept=<table>)."
            task.group = LifecycleBasePlugin.VERIFICATION_GROUP
            task.migrationDirs.from(extension.migrationDirs)
            task.migrationFiles.from(migrationFilesView)
            task.migrationDirOrder.set(migrationDirOrder)
            task.failOver.set(extension.failOver)
            task.assumeTypes.set(extension.assumeTypes)
            task.parser.set(extension.parser)
            task.rootDirectory.set(project.layout.projectDirectory)
            task.baselineFile.set(extension.baselineFile)
        }
        // Keyed on lifecycle-base (owner of the check task), not base: base applies lifecycle-base,
        // but a project applying lifecycle-base directly has check too and must still wire the gate.
        project.pluginManager.withPlugin("lifecycle-base") {
            project.tasks.named(LifecycleBasePlugin.CHECK_TASK_NAME).configure { check ->
                check.dependsOn(rowdietCheck)
            }
        }
    }
}
