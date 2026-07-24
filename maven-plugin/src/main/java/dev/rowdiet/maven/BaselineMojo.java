package dev.rowdiet.maven;

import dev.rowdiet.Analysis;
import dev.rowdiet.Baseline;
import dev.rowdiet.Rowdiet;
import dev.rowdiet.RowdietException;
import java.util.ArrayList;
import java.util.List;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;

/**
 * Writes the committed freeze-known-debt file. Without {@code -Drowdiet.accept}: full rewrite —
 * entries for every non-ignored table still over {@code failOver}. With a comma-separated
 * {@code -Drowdiet.accept=<table>[,<table>]}: surgical — refreshes exactly the named entries,
 * leaving the rest of the file untouched; requires an existing baseline.
 */
public final class BaselineMojo extends AbstractRowdietMojo {
    private String accept;

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        Analysis analysis;
        try {
            analysis = Rowdiet.analyzeSources(collectSources(), configBuilder().build());
        } catch (RowdietException e) {
            throw new MojoExecutionException("rowdiet: " + e.getMessage(), e);
        }
        List<String> accepted = parseAccept();
        Baseline baseline;
        if (accepted.isEmpty()) {
            baseline = Baseline.fromAnalysis(analysis, failOver);
        } else {
            if (!baselineFile.isFile()) {
                throw new MojoFailureException(
                        "rowdiet: cannot accept without an existing baseline file: " + baselineFile);
            }
            try {
                baseline = Baseline.read(baselineFile.toPath()).accept(analysis, accepted);
            } catch (RowdietException e) {
                throw new MojoFailureException("rowdiet: " + e.getMessage(), e);
            }
        }
        baseline.write(baselineFile.toPath());
        if (accepted.isEmpty()) {
            getLog().info("rowdiet: baseline rewritten — " + baseline.tables().size()
                    + " table(s) over the " + failOver + " B/row gate recorded in " + baselineFile);
        } else {
            getLog().info("rowdiet: baseline entries accepted for " + String.join(", ", accepted)
                    + " — now " + baseline.tables().size() + " entrie(s) in " + baselineFile);
        }
    }

    private List<String> parseAccept() {
        List<String> names = new ArrayList<>();
        if (accept == null) {
            return names;
        }
        for (String name : accept.split(",")) {
            String trimmed = name.trim();
            if (!trimmed.isEmpty()) {
                names.add(trimmed);
            }
        }
        return names;
    }
}
