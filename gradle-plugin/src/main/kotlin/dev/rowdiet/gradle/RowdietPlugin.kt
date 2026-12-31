package dev.rowdiet.gradle

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.Directory
import org.gradle.language.base.plugins.LifecycleBasePlugin

/** Registers the `rowdiet` extension and the task `rowdietCheck`, and lets `check` run it. */
class RowdietPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val extension = project.extensions.create("rowdiet", RowdietExtension::class.java)
        extension.migrationDirs.convention(defaultDirectory(project))
        extension.reportFile.convention(project.layout.buildDirectory.file("reports/rowdiet/rowdiet.json"))
        project.tasks.register(TASK_NAME, RowdietCheckTask::class.java) { task ->
            task.description = "Finds the columns that a Postgres migration puts in a wasteful order (rowdiet)."
            task.migrationDirs.from(extension.migrationDirs)
            task.after.set(extension.after)
            task.assumeTypes.set(extension.assumeTypes)
            task.reportFile.set(extension.reportFile)
        }
        // A root project can have no other plugin, and `check` would leave it out without a word.
        project.pluginManager.apply(LifecycleBasePlugin::class.java)
        project.tasks.named(LifecycleBasePlugin.CHECK_TASK_NAME).configure { check ->
            check.dependsOn(project.tasks.withType(RowdietCheckTask::class.java))
        }
    }

    internal companion object {
        const val TASK_NAME = "rowdietCheck"

        /** The only folder that may be missing, because a build can apply the plugin to modules without migrations. */
        fun defaultDirectory(project: Project): Directory =
            project.layout.projectDirectory.dir("src/main/resources/db/migration")
    }
}
