package dev.rowdiet.gradle;

import dev.rowdiet.Analysis;
import dev.rowdiet.Rowdiet;
import dev.rowdiet.RowdietConfig;
import dev.rowdiet.internal.MigrationFiles;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import javax.inject.Inject;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.FileTree;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.logging.LogLevel;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.IgnoreEmptyDirectories;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.VerificationException;
import org.gradle.language.base.plugins.LifecycleBasePlugin;
import org.gradle.work.DisableCachingByDefault;

/**
 * Fails when a migration puts its columns in a wasteful order, and says which ones to move. Runs in-process: no native
 * binaries, no database. The plugin registers {@code rowdietCheck}. Register another task of this type for folders that
 * count their versions on their own.
 */
@DisableCachingByDefault(because = "a result from the cache would hide the warnings")
public abstract class RowdietCheckTask extends DefaultTask {
    private final File rootDirectory = getProject().getRootDir();
    private final File defaultDirectory = RowdietPlugin.defaultDirectory(getProject()).getAsFile();

    public RowdietCheckTask() {
        setGroup(LifecycleBasePlugin.VERIFICATION_GROUP);
        getReportFile().convention(
                getProject().getLayout().getBuildDirectory().file("reports/rowdiet/" + getName() + ".json"));
        getOutputs().upToDateWhen(task -> !((RowdietCheckTask) task).warned().exists());
    }

    /** The folders to check. Their files form one sequence of versions. */
    @Internal
    public abstract ConfigurableFileCollection getMigrationDirs();

    /** Check only the migrations after this version. */
    @Input
    @Optional
    public abstract Property<String> getAfter();

    /** Describes unknown column types, as {@link RowdietExtension#getAssumeTypes} does. */
    @Input
    public abstract MapProperty<String, String> getAssumeTypes();

    /** Convention: {@code build/reports/rowdiet/<task name>.json}. */
    @OutputFile
    public abstract RegularFileProperty getReportFile();

    /** The files that the check reads, so that the task runs again after each change. */
    @InputFiles
    @IgnoreEmptyDirectories
    @PathSensitive(PathSensitivity.RELATIVE)
    public FileTree getMigrationFiles() {
        return getMigrationDirs().getAsFileTree().matching(patterns -> patterns
                .include(file -> file.isDirectory() || MigrationFiles.hasSqlExtension(file.getName()))
                .exclude("**/.*", "**/.*/**"));
    }

    /** Files without a version are read in the order of their folders. */
    @Input
    public List<String> getMigrationDirOrder() {
        return getMigrationDirs().getFiles().stream().map(File::getPath).collect(Collectors.toList());
    }

    /** Injected so environment reads happen per execution; the daemon's own environment can be stale. */
    @Inject
    protected abstract ProviderFactory getProviderFactory();

    @TaskAction
    public void check() throws IOException {
        File report = getReportFile().get().getAsFile();
        report.delete();
        warned().delete();
        List<Path> dirs = getMigrationDirs().getFiles().stream()
                .map(File::toPath)
                .filter(dir -> !dir.equals(defaultDirectory.toPath()) || MigrationFiles.areIn(dir))
                .collect(Collectors.toList());
        if (dirs.isEmpty() && !getMigrationDirs().isEmpty()) {
            getLogger().warn("rowdiet: nothing to check, there are no .sql files in {}", defaultDirectory);
            return;
        }
        boolean inActions = "true".equals(environment("GITHUB_ACTIONS"));
        String checkout = inActions ? environment("GITHUB_WORKSPACE") : null;
        Analysis analysis = Rowdiet.analyzeSources(
                MigrationFiles.read(dirs, rootDirectory.toPath(), checkout),
                RowdietConfig.defaults().after(getAfter().getOrNull()).assumeTypes(getAssumeTypes().get()),
                getName().equals(RowdietPlugin.TASK_NAME)
                        ? "rowdiet { after = \"{}\" }"
                        : "after = \"{}\" in the task " + getName());
        Files.writeString(report.toPath(), analysis.json());
        if (inActions) {
            analysis.githubCommands().forEach(command -> getLogger().quiet(command));
        }
        String text = analysis.text().stripTrailing();
        if (analysis.status() == Analysis.Status.FINDINGS) {
            throw new VerificationException(text);
        }
        boolean clean = analysis.status() == Analysis.Status.CLEAN;
        if (!clean) {
            warned().createNewFile();
        }
        getLogger().log(clean || inActions ? LogLevel.INFO : LogLevel.WARN, text);
    }

    /** Exists after a run with warnings. Such a run is not up to date, so the warnings stay visible. */
    private File warned() {
        return new File(getTemporaryDir(), "warned");
    }

    private String environment(String name) {
        return getProviderFactory().environmentVariable(name).getOrNull();
    }
}
