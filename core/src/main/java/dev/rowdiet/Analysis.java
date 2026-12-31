package dev.rowdiet;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

/** The result of one run. */
public final class Analysis {
    private final List<Finding> findings;
    private final String cleanAfter;
    private final String text;
    private final String github;
    private final String rawJson;

    Analysis(List<Finding> findings, String cleanAfter, String text, String github, String rawJson) {
        this.findings = List.copyOf(findings);
        this.cleanAfter = cleanAfter;
        this.text = text;
        this.github = github;
        this.rawJson = rawJson;
    }

    /** The column orders to change, in file order. Empty means that all is well. */
    public List<Finding> findings() {
        return findings;
    }

    /**
     * The newest version with a finding or a warning. A check after it has none of them. Empty when they have no
     * versions, or when two folders use the same version.
     */
    public Optional<String> cleanAfter() {
        return Optional.ofNullable(cleanAfter);
    }

    /** The report for a log: findings and warnings, or one line {@code ok: ...} when there are none. */
    public String text() {
        return text;
    }

    /** Whether there is neither a finding nor a warning. */
    public boolean clean() {
        return findings.isEmpty() && text.lines().count() == 1;
    }

    /**
     * The same report. It ends with the way to leave out the migrations that have run already:
     * {@code afterSetting} spells {@link RowdietConfig#after()} for a version.
     */
    public String text(UnaryOperator<String> afterSetting) {
        if (cleanAfter == null) {
            return text;
        }
        return text + "If these migrations have run in production already, leave them out: "
                + afterSetting.apply(cleanAfter) + "\n";
    }

    /** The same report with a workflow command for each finding, which GitHub shows next to the migration. */
    public String github() {
        return github;
    }

    /** The module's output, unmodified. It also holds the version of the module and describes every table. */
    public String rawJson() {
        return rawJson;
    }
}
