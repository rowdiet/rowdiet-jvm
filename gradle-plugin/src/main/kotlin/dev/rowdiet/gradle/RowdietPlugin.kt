package dev.rowdiet.gradle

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
        val rowdietCheck = project.tasks.register("rowdietCheck", RowdietCheckTask::class.java) { task ->
            task.description = "Checks migration DDL for avoidable alignment padding (rowdiet)."
            task.group = LifecycleBasePlugin.VERIFICATION_GROUP
            task.migrationDirs.from(extension.migrationDirs)
            task.migrationFiles.from(
                extension.migrationDirs.asFileTree.matching { patterns ->
                    patterns.include("**/*.sql", "**/*.SQL")
                }
            )
            task.failOver.set(extension.failOver)
            task.assumeTypes.set(extension.assumeTypes)
            task.parser.set(extension.parser)
            task.rootDirectory.set(project.layout.projectDirectory)
            task.reportFile.set(extension.reportFile)
        }
        project.pluginManager.withPlugin("base") {
            project.tasks.named(LifecycleBasePlugin.CHECK_TASK_NAME).configure { check ->
                check.dependsOn(rowdietCheck)
            }
        }
    }
}
