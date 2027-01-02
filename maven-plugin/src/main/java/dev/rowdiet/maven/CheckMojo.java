package dev.rowdiet.maven;

import dev.rowdiet.Analysis;
import dev.rowdiet.Fixed;
import dev.rowdiet.Rowdiet;
import dev.rowdiet.RowdietConfig;
import dev.rowdiet.RowdietException;
import dev.rowdiet.internal.MigrationFiles;
import dev.rowdiet.internal.Shell;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;

/**
 * Fails when a migration puts its columns in a wasteful order, and says which ones to move. Bound to {@code verify}
 * by default. Parameter injection comes from the hand-written {@code META-INF/maven/plugin.xml}.
 */
public final class CheckMojo extends AbstractMojo {
    private File pomFile;
    private File rootDirectory;
    private String executionId;
    /** An enum of Maven that the plugin API does not have. */
    private Object source;
    private List<?> modules;
    private List<?> reactorProjects;
    private List<String> activeProfiles;
    private Map<String, List<String>> injectedProfileIds;
    private List<File> migrationDirs = List.of();
    private String after;
    private String fixAfter;
    private Map<String, String> assumeTypes = Map.of();
    private File reportFile;
    private boolean skip;

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        if (skip) {
            getLog().info("rowdiet: skipped");
            return;
        }
        Path defaultDirectory = pomFile.toPath().resolveSibling("src/main/resources/db/migration");
        List<Path> dirs = migrationDirs.isEmpty()
                ? List.of(defaultDirectory)
                : migrationDirs.stream().map(File::toPath).collect(Collectors.toList());
        boolean inActions = "true".equals(System.getenv("GITHUB_ACTIONS"));
        String checkout = inActions ? System.getenv("GITHUB_WORKSPACE") : null;
        Analysis analysis;
        try {
            Files.deleteIfExists(reportFile.toPath());
            if (migrationDirs.isEmpty() && !MigrationFiles.areIn(defaultDirectory)) {
                getLog().info("rowdiet: nothing to check, there are no .sql files in " + defaultDirectory);
                return;
            }
            MigrationFiles migrations = MigrationFiles.read(dirs, rootDirectory.toPath(), checkout);
            RowdietConfig config = RowdietConfig.defaults()
                    .after(after)
                    .assumeTypes(assumeTypes)
                    .shownAs("<after>{}</after>", fixCommand("{}"));
            analysis = fixAfter == null
                    ? Rowdiet.analyzeSources(migrations.sources(), config)
                    : fix(migrations, config);
            Files.createDirectories(reportFile.toPath().getParent());
            Files.writeString(reportFile.toPath(), analysis.json());
        } catch (RowdietException e) {
            throw new MojoExecutionException(e.getMessage(), e);
        } catch (IOException e) {
            throw new MojoExecutionException("rowdiet: cannot write " + reportFile + ": " + e, e);
        }
        if (inActions) {
            // Maven 4 puts a prefix in front of what goes through System.out, and GitHub wants the command first.
            PrintStream stdout =
                    new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8);
            analysis.githubCommands().forEach(command -> stdout.print(command + "\n"));
        }
        // One call for all lines, because a parallel build mixes the lines of its modules.
        String report = analysis.text().stripTrailing();
        if (analysis.status() == Analysis.Status.FINDINGS) {
            getLog().error(report);
            throw new MojoFailureException("rowdiet: some columns should move, see above");
        }
        if (analysis.status() == Analysis.Status.CLEAN) {
            getLog().info(report);
        } else {
            getLog().warn(report);
        }
    }

    private Analysis fix(MigrationFiles migrations, RowdietConfig config) throws MojoExecutionException {
        // The property reaches every execution in every module, and a version that is new here can be an old one there.
        if (reactorProjects.size() > 1 || !source.toString().equals("CLI")) {
            throw new MojoExecutionException("rowdiet: each check has its own versions, so name one for the edits and "
                    + "run it alone, for example: " + fixCommand("VERSION"));
        }
        Fixed fixed = Rowdiet.fixSources(migrations.sources(), config, fixAfter);
        migrations.write(fixed.changed());
        fixed.edits().lines().forEach(getLog()::info);
        return fixed.analysis();
    }

    /** Runs this execution in this module only, with the profiles that the user has chosen for it. */
    private String fixCommand(String hasRun) {
        // Git can have it without the executable bit, for example when somebody has added it on Windows.
        String maven = Files.isExecutable(Shell.folder().resolve("mvnw")) ? "./mvnw " : "mvn ";
        // Polyglot Maven writes a POM for the time of the build, next to that of the user.
        Path userPom = pomFile.toPath().resolveSibling(pomFile.getName().replaceFirst("^\\.polyglot\\.", ""));
        Path project = userPom.endsWith("pom.xml") ? userPom.getParent() : userPom;
        Set<String> inPoms = injectedProfileIds.entrySet().stream()
                // Another machine does not have those of the settings.
                .filter(pom -> !pom.getKey().equals("external"))
                .flatMap(pom -> pom.getValue().stream())
                .collect(Collectors.toSet());
        String profiles = activeProfiles.stream().filter(inPoms::contains).collect(Collectors.joining(","));
        // In Maven 4, -pl would take the modules below this one, too.
        return maven + Shell.option("-f", project)
                + (profiles.isEmpty() ? "" : "-P" + profiles + " ")
                + (modules.isEmpty() ? "" : "-N ")
                + "rowdiet:check@" + executionId + " -Drowdiet.fixAfter=" + hasRun;
    }
}
