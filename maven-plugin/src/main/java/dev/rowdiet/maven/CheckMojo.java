package dev.rowdiet.maven;

import dev.rowdiet.Analysis;
import dev.rowdiet.Rowdiet;
import dev.rowdiet.RowdietConfig;
import dev.rowdiet.RowdietException;
import dev.rowdiet.internal.GithubActions;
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
    private List<File> migrationDirs;
    private String after;
    private Map<String, String> assumeTypes;
    private File reportFile;
    private boolean skip;

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        if (skip) {
            getLog().info("rowdiet: skipped");
            return;
        }
        boolean inActions = "true".equals(System.getenv("GITHUB_ACTIONS"));
        Path root = rootDirectory.toPath();
        Path defaultDirectory = basedir.toPath().resolve("src/main/resources/db/migration");
        boolean configured = migrationDirs != null && !migrationDirs.isEmpty();
        List<Path> dirs = configured
                ? migrationDirs.stream().map(File::toPath).collect(Collectors.toList())
                : List.of(defaultDirectory);
        Analysis analysis;
        try {
            Files.deleteIfExists(reportFile.toPath());
            if (!configured && !MigrationFiles.areIn(defaultDirectory)) {
                getLog().info("rowdiet: nothing to check, there are no .sql files in " + defaultDirectory);
                return;
            }
            analysis = Rowdiet.analyzeSources(
                    MigrationFiles.read(
                            inActions ? GithubActions.checkoutRoot(root, System.getenv("GITHUB_WORKSPACE")) : root,
                            dirs),
                    config());
            Files.createDirectories(reportFile.toPath().getParent());
            Files.writeString(reportFile.toPath(), analysis.rawJson());
        } catch (RowdietException e) {
            throw new MojoExecutionException(e.getMessage(), e);
        } catch (IOException e) {
            throw new MojoExecutionException("rowdiet: cannot write " + reportFile + ": " + e, e);
        }
        if (inActions) {
            // Maven 4 puts a prefix in front of what goes through System.out, and GitHub wants the command first.
            PrintStream stdout =
                    new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8);
            GithubActions.commands(analysis).forEach(command -> stdout.print(command + "\n"));
        }
        // One call for all lines, because a parallel build mixes the lines of its modules.
        String report = analysis.text(version -> "<after>" + version + "</after>").stripTrailing();
        if (!analysis.findings().isEmpty()) {
            getLog().error(report);
            throw new MojoFailureException("rowdiet: some columns should move, see above");
        }
        if (analysis.clean()) {
            getLog().info(report);
        } else {
            getLog().warn(report);
        }
    }

    private RowdietConfig config() {
        RowdietConfig.Builder builder = RowdietConfig.builder();
        if (after != null) {
            builder.after(after);
        }
        if (assumeTypes != null) {
            builder.assumeTypes(assumeTypes);
        }
        return builder.build();
    }
}
