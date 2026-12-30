package dev.rowdiet;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * GitHub Actions rendering: workflow-command annotations (mirroring the CLI's
 * {@code --format github} verdict mapping) plus a job-summary markdown table. Three things the
 * runner demands are handled here so emitters don't have to: toolkit-exact escaping, the
 * 10-annotations-per-severity-per-step budget (overflow is otherwise dropped silently), and
 * repo-root-relative paths via {@code pathPrefix}. The summary is never budgeted — it is the
 * surface that survives the caps.
 *
 * <p>Unlike the CLI, this does not spend a {@code ::notice} slot on a "N suppressed" annotation
 * (so all ten notice slots carry findings); the dropped count is returned in {@link Output#dropped}
 * for the adapter to log instead.
 */
public final class GithubReport {
    private static final int MESSAGE_CAP_BYTES = 4000;

    private GithubReport() {
    }

    public static final class Output {
        private final List<String> commands;
        private final long dropped;
        private final String summaryMarkdown;

        Output(List<String> commands, long dropped, String summaryMarkdown) {
            this.commands = List.copyOf(commands);
            this.dropped = dropped;
            this.summaryMarkdown = summaryMarkdown;
        }

        /** Budgeted {@code ::error}/{@code ::warning}/{@code ::notice} lines, report order. */
        public List<String> commands() {
            return commands;
        }

        /** Findings that did not fit the per-severity budget (they are still in the summary). */
        public long dropped() {
            return dropped;
        }

        /** Full GitHub-flavored-markdown report for {@code $GITHUB_STEP_SUMMARY}. */
        public String summaryMarkdown() {
            return summaryMarkdown;
        }
    }

    /**
     * @param pathPrefix prepended to every origin to make paths repo-root-relative (empty when
     *                   the analyzed project is the repo root); use {@code /} separators and a
     *                   trailing {@code /}
     * @param maxPerSeverity per-step runner cap per severity; GitHub's is 10
     */
    public static Output render(Analysis analysis, String pathPrefix, int maxPerSeverity) {
        Budget budget = new Budget(maxPerSeverity);
        Map<String, TableVerdict> verdicts = analysis.gate().map(GateResult::verdicts).orElse(Map.of());
        for (TableReport table : analysis.tables()) {
            if (table.ignored() || table.avoidableBytesPerRow() == 0) {
                continue;
            }
            TableVerdict verdict = verdicts.get(table.name());
            boolean failing = verdict != null && verdict.verdict().failing();
            String message = "table " + table.name() + ": " + table.avoidableBytesPerRow()
                    + " B/row avoidable (" + tierLabel(table.tier()) + ") — suggested order: "
                    + String.join(", ", table.suggestedOrder());
            budget.add(failing ? "error" : "warning", pathPrefix + table.origin().source(),
                    table.origin().line(), title(verdict), message);
        }
        for (Note note : analysis.notes()) {
            String severity = note.kind() == NoteKind.SKIPPED_STATEMENT ? "warning" : "notice";
            budget.add(severity, pathPrefix + note.origin().source(), note.origin().line(),
                    "rowdiet " + note.kind().label(), note.detail());
        }
        analysis.gate().ifPresent(gate -> {
            if (!gate.orphaned().isEmpty()) {
                budget.addFileless("warning", "rowdiet baseline",
                        "orphaned baseline entries (no matching table): " + String.join(", ", gate.orphaned()));
            }
            if (!gate.expired().isEmpty()) {
                budget.addFileless("warning", "rowdiet baseline",
                        "expired baseline entries (layout changed, table within fail-over): "
                                + String.join(", ", gate.expired()));
            }
        });
        return new Output(budget.commands, budget.dropped, summaryMarkdown(analysis, pathPrefix));
    }

    private static String title(TableVerdict verdict) {
        if (verdict == null) {
            return "rowdiet";
        }
        switch (verdict.verdict()) {
            case REGRESSION:
                return "rowdiet regression";
            case GROWN_SINCE_BASELINE:
                return "rowdiet grown-since-baseline";
            case MODIFIED_SINCE_BASELINE:
                return "rowdiet modified-since-baseline";
            case PASS:
            case NEW_VIOLATION:
            case RATCHET_OPPORTUNITY:
            case INCOMPLETE:
                return "rowdiet";
        }
        throw new IllegalStateException("unreachable");
    }

    private static final class Budget {
        private final int maxPerSeverity;
        private final List<String> commands = new ArrayList<>();
        private int errors;
        private int warnings;
        private int notices;
        private long dropped;

        Budget(int maxPerSeverity) {
            this.maxPerSeverity = maxPerSeverity;
        }

        void add(String severity, String file, int line, String title, String message) {
            emit(severity, "::" + severity + " file=" + escapeProperty(file) + ",line=" + line
                    + ",title=" + escapeProperty(title) + "::" + escapeData(cap(message)));
        }

        void addFileless(String severity, String title, String message) {
            emit(severity, "::" + severity + " title=" + escapeProperty(title) + "::" + escapeData(cap(message)));
        }

        private void emit(String severity, String command) {
            int used;
            switch (severity) {
                case "error":
                    used = errors++;
                    break;
                case "warning":
                    used = warnings++;
                    break;
                default:
                    used = notices++;
            }
            if (used < maxPerSeverity) {
                commands.add(command);
            } else {
                dropped++;
            }
        }
    }

    private static String summaryMarkdown(Analysis analysis, String pathPrefix) {
        StringBuilder sb = new StringBuilder(512);
        sb.append("### rowdiet\n\n");
        long wasteful = analysis.tables().stream()
                .filter(t -> !t.ignored() && t.avoidableBytesPerRow() > 0)
                .count();
        long skipped = analysis.notes().stream()
                .filter(n -> n.kind() == NoteKind.SKIPPED_STATEMENT)
                .count();
        sb.append(analysis.tables().size()).append(" table(s) analyzed — ").append(wasteful)
                .append(" with avoidable waste, ").append(skipped).append(" statement(s) skipped.");
        analysis.gate().ifPresent(gate -> {
            if (gate.exceeded()) {
                sb.append(" **FAIL: ").append(TextReport.failureParts(gate)).append("**");
            }
        });
        sb.append("\n\n");
        Map<String, TableVerdict> verdicts = analysis.gate().map(GateResult::verdicts).orElse(Map.of());
        List<TableReport> rows = new ArrayList<>();
        for (TableReport table : analysis.tables()) {
            TableVerdict verdict = verdicts.get(table.name());
            boolean interesting = !table.ignored()
                    && (table.avoidableBytesPerRow() > 0 || (verdict != null && verdict.verdict() != GateVerdict.PASS));
            if (interesting) {
                rows.add(table);
            }
        }
        if (!rows.isEmpty()) {
            sb.append("| Table | Verdict | Avoidable B/row | Allowance | Origin |\n|---|---|---|---|---|\n");
            for (TableReport table : rows) {
                TableVerdict verdict = verdicts.get(table.name());
                sb.append("| `").append(markdownCell(table.name())).append("` | ")
                        .append(verdict == null ? "—" : verdictLabel(verdict.verdict())).append(" | ")
                        .append(table.avoidableBytesPerRow()).append(" | ")
                        .append(verdict != null && verdict.allowed().isPresent()
                                ? String.valueOf(verdict.allowed().getAsLong()) : "—")
                        .append(" | `").append(markdownCell(pathPrefix + table.origin().source())).append(':')
                        .append(table.origin().line()).append("` |\n");
            }
            sb.append('\n');
        }
        if (!analysis.notes().isEmpty()) {
            sb.append("Notes:\n");
            for (Note note : analysis.notes()) {
                sb.append("- `").append(markdownCell(pathPrefix + note.origin().source())).append(':')
                        .append(note.origin().line()).append("` [").append(note.kind().label()).append("] ")
                        .append(markdownCell(note.detail())).append('\n');
            }
            sb.append('\n');
        }
        analysis.gate().ifPresent(gate -> {
            if (!gate.orphaned().isEmpty()) {
                sb.append("Baseline entries without a matching table: ")
                        .append(String.join(", ", gate.orphaned())).append("\n\n");
            }
            if (!gate.expired().isEmpty()) {
                sb.append("Expired baseline entries: ").append(String.join(", ", gate.expired())).append("\n\n");
            }
        });
        return sb.toString();
    }

    private static String verdictLabel(GateVerdict verdict) {
        switch (verdict) {
            case PASS:
                return "pass";
            case NEW_VIOLATION:
                return "new violation";
            case REGRESSION:
                return "**regression**";
            case GROWN_SINCE_BASELINE:
                return "**grown since baseline**";
            case MODIFIED_SINCE_BASELINE:
                return "**modified since baseline**";
            case RATCHET_OPPORTUNITY:
                return "ratchet opportunity";
            case INCOMPLETE:
                return "incomplete";
        }
        throw new IllegalStateException("unreachable");
    }

    /**
     * Caps the message at 4000 UTF-8 bytes before escaping, on a char boundary — mirroring the
     * CLI, so the runner's 4096-byte annotation limit never truncates mid-escape-sequence.
     */
    static String cap(String message) {
        if (message.getBytes(StandardCharsets.UTF_8).length <= MESSAGE_CAP_BYTES) {
            return message;
        }
        int end = message.length();
        while (end > 0 && message.substring(0, end).getBytes(StandardCharsets.UTF_8).length > MESSAGE_CAP_BYTES) {
            end--;
        }
        return message.substring(0, end);
    }

    private static String markdownCell(String value) {
        return value.replace("|", "\\|").replace("`", "'").replace("\n", " ");
    }

    /**
     * The {@code pathPrefix} for a project living inside a checked-out repo: the project root
     * relativized against {@code $GITHUB_WORKSPACE}, symlink-safe, {@code /}-separated, with a
     * trailing {@code /} — or empty when the workspace is unset, equal to the root, or unrelated.
     */
    public static String repoRelativePrefix(Path projectRoot, String githubWorkspace) {
        if (githubWorkspace == null || githubWorkspace.isEmpty()) {
            return "";
        }
        Path root = canonical(projectRoot);
        Path workspace = canonical(Paths.get(githubWorkspace));
        if (root.equals(workspace) || !root.startsWith(workspace)) {
            return "";
        }
        String relative = workspace.relativize(root).toString();
        return relative.replace(root.getFileSystem().getSeparator(), "/") + "/";
    }

    private static Path canonical(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException notResolvable) {
            return path.toAbsolutePath().normalize();
        }
    }

    /** Message-data escaping per actions/toolkit: {@code %}, CR, LF. */
    static String escapeData(String value) {
        return value.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A");
    }

    /** Property-value escaping per actions/toolkit: data escapes plus {@code :} and {@code ,}. */
    static String escapeProperty(String value) {
        return escapeData(value).replace(":", "%3A").replace(",", "%2C");
    }

    private static String tierLabel(Tier tier) {
        switch (tier) {
            case EXACT:
                return "exact — fixed-width only";
            case ESTIMATE:
                return "estimate — long-form varlena scenario";
            case UNKNOWN:
                return "unknown — columns not fully known";
        }
        throw new IllegalStateException("unreachable");
    }
}
