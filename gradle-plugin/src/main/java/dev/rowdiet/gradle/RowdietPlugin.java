package dev.rowdiet.gradle;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.file.Directory;
import org.gradle.language.base.plugins.LifecycleBasePlugin;

/** Registers the {@code rowdiet} extension and the task {@code rowdietCheck}, and lets {@code check} run it. */
public final class RowdietPlugin implements Plugin<Project> {
    static final String TASK_NAME = "rowdietCheck";

    @Override
    public void apply(Project project) {
        RowdietExtension extension = project.getExtensions().create("rowdiet", RowdietExtension.class);
        extension.getMigrationDirs().convention(defaultDirectory(project));
        extension.getReportFile().convention(
                project.getLayout().getBuildDirectory().file("reports/rowdiet/rowdiet.json"));
        project.getTasks().register(TASK_NAME, RowdietCheckTask.class, task -> {
            task.setDescription("Finds the columns that a Postgres migration puts in a wasteful order (rowdiet).");
            task.getMigrationDirs().from(extension.getMigrationDirs());
            task.getAfter().set(extension.getAfter());
            task.getAssumeTypes().set(extension.getAssumeTypes());
            task.getReportFile().set(extension.getReportFile());
        });
        // A root project can have no other plugin, and `check` would leave it out without a word.
        project.getPluginManager().apply(LifecycleBasePlugin.class);
        project.getTasks().named(LifecycleBasePlugin.CHECK_TASK_NAME, check ->
                check.dependsOn(project.getTasks().withType(RowdietCheckTask.class)));
    }

    /** The only folder that may be missing, because a build can apply the plugin to modules without migrations. */
    static Directory defaultDirectory(Project project) {
        return project.getLayout().getProjectDirectory().dir("src/main/resources/db/migration");
    }
}
