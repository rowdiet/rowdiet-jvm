package dev.rowdiet;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** The result of one run. */
public final class Analysis {
    /** How the check ended. */
    public enum Status {
        /** All is well. */
        CLEAN,
        /** Nothing to change, but rowdiet cannot read a table or does not know a type. */
        WARNINGS,
        /** Some columns should move. */
        FINDINGS
    }

    private final Status status;
    private final String text;
    private final List<String> githubCommands;
    private final String json;

    private Analysis(Status status, String text, List<String> githubCommands, String json) {
        this.status = status;
        this.text = text;
        this.githubCommands = githubCommands;
        this.json = json;
    }

    /** Reads the module's output; throws {@link RowdietException} when it holds an error. */
    static Analysis of(String output) {
        String[] parts = output.split("\0");
        if (parts[0].equals("error")) {
            throw new RowdietException("rowdiet: " + parts[1]);
        }
        return new Analysis(
                Status.valueOf(parts[0].toUpperCase(Locale.ROOT)),
                parts[1],
                parts[2].lines().collect(Collectors.toUnmodifiableList()),
                parts[3]);
    }

    public Status status() {
        return status;
    }

    /** The report for a log: findings and warnings, or one line {@code ok: ...} when there are none. */
    public String text() {
        return text;
    }

    /** A workflow command for each finding and warning, which GitHub shows next to the migration. */
    public List<String> githubCommands() {
        return githubCommands;
    }

    /** Everything that rowdiet knows, the same as {@code rowdiet --format json}. */
    public String json() {
        return json;
    }
}
