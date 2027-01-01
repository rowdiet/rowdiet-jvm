package dev.rowdiet.gradle;

import dev.rowdiet.Analysis;
import dev.rowdiet.Fixed;
import dev.rowdiet.Rowdiet;
import dev.rowdiet.RowdietConfig;
import dev.rowdiet.internal.MigrationFiles;
import dev.rowdiet.internal.Shell;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import javax.inject.Inject;
import org.gradle.StartParameter;
import org.gradle.api.DefaultTask;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.FileTree;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.invocation.Gradle;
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
import org.gradle.api.tasks.options.Option;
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
    private final File startDirectory;
    private final String path;
    private final boolean isChosen;

    public RowdietCheckTask() {
        String module = getProject().getBuildTreePath();
        path = (module.equals(":") ? "" : module) + ":" + getName();
        boolean hasModules = !getProject().getChildProjects().isEmpty();
        StartParameter typed = outermost(getProject().getGradle()).getStartParameter();
        startDirectory = typed.getCurrentDir();
        isChosen = hasOption(typed.getTaskNames(), path, hasModules);
        setGroup(LifecycleBasePlugin.VERIFICATION_GROUP);
        getReportFile().convention(
                getProject().getLayout().getBuildDirectory().file("reports/rowdiet/" + getName() + ".json"));
        getOutputs().upToDateWhen(task -> {
            RowdietCheckTask check = (RowdietCheckTask) task;
            return !check.warned().exists() && !check.getFixAfter().isPresent();
        });
    }

    /** The folders to check. Their files form one sequence of versions. */
    @Internal
    public abstract ConfigurableFileCollection getMigrationDirs();

    /** Check only the migrations after this version. */
    @Input
    @Optional
    public abstract Property<String> getAfter();

    /**
     * Moves the columns in the migrations after this version, and then checks. {@code none} stands for no version. It
     * works only as an option on the command line, because the newest version that has run in production is another one
     * each time.
     */
    @Input
    @Optional
    @Option(
            option = "fix-after",
            description = "Moves the columns in the migrations after this version, the newest one that has run in "
                    + "production ('none' if none has run), and then checks.")
    public abstract Property<String> getFixAfter();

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
        MigrationFiles migrations = MigrationFiles.read(dirs, rootDirectory.toPath(), checkout);
        String afterSetting = getName().equals(RowdietPlugin.TASK_NAME)
                ? "rowdiet { after = \"{}\" }"
                : "after = \"{}\" in the task " + getName();
        RowdietConfig config = RowdietConfig.defaults()
                .after(getAfter().getOrNull())
                .assumeTypes(getAssumeTypes().get())
                .shownAs(afterSetting, fixCommand("{}"));
        boolean fixes = getFixAfter().isPresent();
        Analysis analysis = fixes ? fix(migrations, config) : Rowdiet.analyzeSources(migrations.sources(), config);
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
        LogLevel passed = fixes ? LogLevel.LIFECYCLE : LogLevel.INFO;
        getLogger().log(clean || inActions ? passed : LogLevel.WARN, text);
    }

    private Analysis fix(MigrationFiles migrations, RowdietConfig config) {
        if (!isChosen) {
            throw new InvalidUserDataException("rowdiet: each check has its own versions, so name one for the edits, "
                    + "for example: " + fixCommand("VERSION"));
        }
        Fixed fixed = Rowdiet.fixSources(migrations.sources(), config, getFixAfter().get());
        migrations.write(fixed.changed());
        fixed.edits().lines().forEach(getLogger()::lifecycle);
        return fixed.analysis();
    }

    private String fixCommand(String hasRun) {
        // With -p the user can stand in the folder of another build, and a command without it would start that one.
        // Only the scripts of Gradle set this property. An IDE runs in a folder in which nobody types.
        boolean isInShell = System.getProperty("org.gradle.appname") != null;
        String folder = isInShell ? Shell.option("-p", startDirectory.toPath()) : "";
        return "./gradlew " + folder + path + " --fix-after=" + hasRun;
    }

    /**
     * Whether the user has typed the option behind this very task. Gradle gives it to every task with the name, and a
     * version that is new here can have run there long ago.
     */
    private static boolean hasOption(List<String> words, String path, boolean hasModules) {
        String task = "";
        for (String word : words) {
            if (word.startsWith("--fix-after") && names(task, path, hasModules)) {
                return true;
            }
            task = word.startsWith("--") ? task : word;
        }
        return false;
    }

    /** A name without a path, such as {@code rowdietCheck}, stands for the tasks of all modules. */
    private static boolean names(String task, String path, boolean hasModules) {
        boolean isOneTask = task.contains(":") || !hasModules;
        return isOneTask && path.equals(task.startsWith(":") ? task : ":" + task);
    }

    /** The build that the user has started. One that it includes does not know the command line. */
    private static Gradle outermost(Gradle build) {
        return build.getParent() == null ? build : outermost(build.getParent());
    }

    /** Exists after a run with warnings. Such a run is not up to date, so the warnings stay visible. */
    private File warned() {
        return new File(getTemporaryDir(), "warned");
    }

    private String environment(String name) {
        return getProviderFactory().environmentVariable(name).getOrNull();
    }
}
