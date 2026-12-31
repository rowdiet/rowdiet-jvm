package dev.rowdiet.internal;

import dev.rowdiet.Analysis;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.stream.Collectors;

/** What the build tool plugins need when they run in GitHub Actions. */
public final class GithubActions {
    private GithubActions() {
    }

    /**
     * Where the paths of annotations start: the checkout, or {@code projectRoot} when that is not inside
     * {@code githubWorkspace}.
     */
    public static Path checkoutRoot(Path projectRoot, String githubWorkspace) {
        if (githubWorkspace == null || githubWorkspace.isEmpty()) {
            return projectRoot;
        }
        Path workspace = Paths.get(githubWorkspace);
        return MigrationFiles.canonical(projectRoot).startsWith(MigrationFiles.canonical(workspace))
                ? workspace
                : projectRoot;
    }

    /** The workflow commands in {@link Analysis#github()}, one line each. */
    public static List<String> commands(Analysis analysis) {
        return analysis.github().lines().filter(line -> line.startsWith("::")).collect(Collectors.toList());
    }
}
