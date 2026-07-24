package dev.rowdiet.maven;

import dev.rowdiet.Analysis;
import dev.rowdiet.Baseline;
import dev.rowdiet.GateVerdict;
import dev.rowdiet.GithubReport;
import dev.rowdiet.Rowdiet;
import dev.rowdiet.RowdietConfig;
import dev.rowdiet.RowdietException;
import dev.rowdiet.TextReport;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;

/**
 * The gate as a mojo, bound to {@code verify} by default: analyzes migration DDL in-process,
 * honors a committed {@code rowdiet-baseline.json} when present, writes the raw analysis JSON,
 * and fails the build when the gate trips. Under GitHub Actions it also emits budgeted
 * workflow-command annotations and appends the full verdict table to the job summary.
 */
public final class CheckMojo extends AbstractRowdietMojo {
    private File reportFile;
    private boolean skip;
    private boolean failOnDegraded;

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        if (skip) {
            getLog().info("rowdiet: skipped");
            return;
        }
        Baseline baseline = baselineFile != null && baselineFile.isFile()
                ? Baseline.read(baselineFile.toPath())
                : null;
        RowdietConfig.Builder builder = configBuilder().failOnDegraded(failOnDegraded);
        if (baseline != null) {
            builder.baseline(baseline);
        }
        Analysis analysis;
        try {
            analysis = Rowdiet.analyzeSources(collectSources(), builder.build());
        } catch (RowdietException e) {
            throw new MojoExecutionException("rowdiet: " + e.getMessage(), e);
        }
        writeReport(analysis);
        emitGithubOutput(analysis);
        logBaselineBookkeeping(analysis);
        if (analysis.gateExceeded()) {
            for (String line : TextReport.render(analysis).split("\n")) {
                getLog().error(line);
            }
            String summary = analysis.gate()
                    .map(TextReport::failureParts)
                    .orElse("avoidable padding above the gate");
            throw new MojoFailureException("rowdiet: " + summary + " — full report: " + reportFile);
        }
        long wasteful = analysis.tables().stream()
                .filter(t -> !t.ignored() && t.avoidableBytesPerRow() > 0)
                .count();
        getLog().info("rowdiet: " + analysis.tables().size() + " table(s) analyzed, " + wasteful
                + " with avoidable waste (gate " + failOver + " B/row"
                + (baseline == null ? "" : ", " + baseline.tables().size() + " baselined") + ")");
    }

    private void logBaselineBookkeeping(Analysis analysis) {
        analysis.gate().ifPresent(outcome -> {
            if (!outcome.orphaned().isEmpty()) {
                getLog().warn("rowdiet: baseline entries without a matching table (renamed or dropped): "
                        + String.join(", ", outcome.orphaned()) + " — regenerate via rowdiet:baseline");
            }
            if (!outcome.expired().isEmpty()) {
                getLog().warn("rowdiet: expired baseline entries (layout changed, table within the gate): "
                        + String.join(", ", outcome.expired()) + " — regenerate via rowdiet:baseline");
            }
            long ratchets = outcome.count(GateVerdict.RATCHET_OPPORTUNITY);
            if (ratchets > 0) {
                getLog().info("rowdiet: " + ratchets + " table(s) now beat their baselined allowance — "
                        + "tighten via rowdiet:baseline -Drowdiet.accept=<table>");
            }
        });
    }

    private void writeReport(Analysis analysis) throws MojoExecutionException {
        try {
            Files.createDirectories(reportFile.toPath().getParent());
            Files.write(reportFile.toPath(), analysis.rawJson().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new MojoExecutionException("rowdiet: cannot write " + reportFile, e);
        }
    }

    private void emitGithubOutput(Analysis analysis) {
        if (!"true".equals(System.getenv("GITHUB_ACTIONS"))) {
            return;
        }
        String prefix = GithubReport.repoRelativePrefix(basedir.toPath(), System.getenv("GITHUB_WORKSPACE"));
        GithubReport.Output output = GithubReport.render(analysis, prefix, 10);
        for (String command : output.commands()) {
            System.out.println(command);
        }
        if (output.dropped() > 0) {
            System.out.println("rowdiet: " + output.dropped()
                    + " annotation(s) beyond the per-step budget — full findings in the job summary and "
                    + reportFile);
        }
        String summaryPath = System.getenv("GITHUB_STEP_SUMMARY");
        if (summaryPath != null && !summaryPath.isEmpty()) {
            try {
                Files.write(Paths.get(summaryPath), output.summaryMarkdown().getBytes(StandardCharsets.UTF_8),
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                getLog().warn("rowdiet: cannot append the job summary: " + e.getMessage());
            }
        }
    }
}
