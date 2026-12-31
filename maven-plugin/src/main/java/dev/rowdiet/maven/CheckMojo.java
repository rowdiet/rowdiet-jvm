package dev.rowdiet.maven;

import dev.rowdiet.Analysis;
import dev.rowdiet.Rowdiet;
import dev.rowdiet.RowdietConfig;
import dev.rowdiet.RowdietException;
import dev.rowdiet.internal.MigrationFiles;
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
import java.util.stream.Collectors;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;

/**
 * Fails when a migration puts its columns in a wasteful order, and says which ones to move. Bound to {@code verify}
 * by default. Parameter injection comes from the hand-written {@code META-INF/maven/plugin.xml}.
 */
public final class CheckMojo extends AbstractMojo {
    private File basedir;
    private File rootDirectory;
    private List<File> migrationDirs = List.of();
    private String after;
    private Map<String, String> assumeTypes = Map.of();
    private File reportFile;
    private boolean skip;

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        if (skip) {
            getLog().info("rowdiet: skipped");
            return;
        }
        Path defaultDirectory = basedir.toPath().resolve("src/main/resources/db/migration");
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
            analysis = Rowdiet.analyzeSources(
                    MigrationFiles.read(dirs, rootDirectory.toPath(), checkout),
                    RowdietConfig.defaults().after(after).assumeTypes(assumeTypes),
                    "<after>{}</after>");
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
        switch (analysis.status()) {
            case CLEAN:
                getLog().info(report);
                return;
            case WARNINGS:
                getLog().warn(report);
                return;
            case FINDINGS:
                getLog().error(report);
                throw new MojoFailureException("rowdiet: some columns should move, see above");
        }
    }
}
