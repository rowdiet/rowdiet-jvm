package dev.rowdiet;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Human-readable report, mirroring the CLI's default text output (baseline hints are worded
 * tool-neutrally — the CLI says {@code --accept}, adapters name their own acceptance affordance).
 */
public final class TextReport {
    private TextReport() {
    }

    public static String render(Analysis analysis) {
        return render(analysis, false);
    }

    public static String render(Analysis analysis, boolean failOnDegraded) {
        StringBuilder out = new StringBuilder();
        Map<String, TableVerdict> verdicts = analysis.gate().map(GateResult::verdicts).orElse(Map.of());
        for (TableReport table : analysis.tables()) {
            renderTable(out, table, verdicts.get(table.name()));
        }
        if (!analysis.notes().isEmpty()) {
            out.append("notes:\n");
            for (Note note : analysis.notes()) {
                out.append("  ").append(note.origin()).append(" [").append(note.kind().label()).append("] ")
                        .append(note.detail()).append('\n');
            }
        }
        long wasteful = analysis.tables().stream()
                .filter(t -> !t.ignored() && t.avoidableBytesPerRow() > 0)
                .count();
        long skipped = analysis.notes().stream()
                .filter(n -> n.kind() == NoteKind.SKIPPED_STATEMENT)
                .count();
        out.append(analysis.tables().size()).append(" table(s) analyzed — ").append(wasteful)
                .append(" with avoidable waste, ").append(skipped).append(" statement(s) skipped\n");
        analysis.gate().ifPresent(gate -> renderGateSummary(out, gate, failOnDegraded));
        return out.toString();
    }

    /** The FAIL line's verdict breakdown, also used by {@link RowdietAssert} and adapters. */
    public static String failureParts(GateResult gate) {
        List<String> parts = new ArrayList<>();
        long newViolations = gate.count(GateVerdict.NEW_VIOLATION);
        long regressions = gate.count(GateVerdict.REGRESSION);
        long grown = gate.count(GateVerdict.GROWN_SINCE_BASELINE);
        long modified = gate.count(GateVerdict.MODIFIED_SINCE_BASELINE);
        if (newViolations > 0) {
            parts.add(newViolations + " table(s) over the fail-over gate");
        }
        if (regressions > 0) {
            parts.add(regressions + " regression(s) vs baseline");
        }
        if (grown > 0) {
            parts.add(grown + " grown since baseline");
        }
        if (modified > 0) {
            parts.add(modified + " modified since baseline");
        }
        if (parts.isEmpty() && gate.exceeded()) {
            parts.add("degraded analysis (failOnDegraded)");
        }
        return String.join(", ", parts);
    }

    private static void renderGateSummary(StringBuilder out, GateResult gate, boolean failOnDegraded) {
        if (gate.degraded()) {
            out.append("degraded: ").append(gate.skippedStatements()).append(" statement(s) skipped, ")
                    .append(gate.incompleteTables()).append(" table(s) incomplete");
            if (!failOnDegraded) {
                out.append(" — enable failOnDegraded to gate on this");
            }
            out.append('\n');
        }
        if (gate.exceeded()) {
            out.append("FAIL: ").append(failureParts(gate)).append('\n');
        }
        long ratchets = gate.count(GateVerdict.RATCHET_OPPORTUNITY);
        if (ratchets > 0) {
            out.append("baseline: ").append(ratchets)
                    .append(" table(s) now beat their allowance — tighten by accepting or re-baselining\n");
        }
        if (!gate.orphaned().isEmpty()) {
            out.append("baseline: orphaned entries (no matching table): ")
                    .append(String.join(", ", gate.orphaned())).append('\n');
        }
        if (!gate.expired().isEmpty()) {
            out.append("baseline: expired entries (layout changed, table within fail-over): ")
                    .append(String.join(", ", gate.expired())).append('\n');
        }
    }

    private static void renderTable(StringBuilder out, TableReport t, TableVerdict verdict) {
        if (t.ignored()) {
            out.append("∅ ").append(t.name()).append(" (").append(t.origin())
                    .append(") — ignored (rowdiet:ignore)\n");
            return;
        }
        if (t.incomplete() || t.natts() == 0) {
            out.append("◌ ").append(t.name()).append(" (").append(t.origin()).append(") — ")
                    .append(t.natts() == 0 ? "no modeled columns" : "columns not fully known")
                    .append(" — not analyzable\n");
            renderFlags(out, t);
            renderVerdict(out, t, verdict);
            return;
        }
        if (t.avoidableBytesPerRow() == 0) {
            out.append("✓ ").append(t.name()).append(" (").append(t.origin()).append(") — ")
                    .append(zeroAvoidableDetail(t)).append(" [").append(tierLabel(t.tier())).append("]\n");
            renderFlags(out, t);
            renderVerdict(out, t, verdict);
            return;
        }
        out.append("■ ").append(t.name()).append(" (").append(t.origin()).append(") — ").append(t.natts())
                .append(" columns — ").append(tierLabel(t.tier())).append('\n');
        out.append("  current  : ").append(statsLine(t.current())).append('\n');
        out.append("  suggested: ").append(statsLine(t.suggested())).append(" → ")
                .append(t.avoidableBytesPerRow()).append(" B/row avoidable\n");
        out.append("  order    : ").append(String.join(", ", t.suggestedOrder())).append('\n');
        renderFlags(out, t);
        renderVerdict(out, t, verdict);
    }

    private static void renderVerdict(StringBuilder out, TableReport t, TableVerdict verdict) {
        if (verdict == null) {
            return;
        }
        switch (verdict.verdict()) {
            case REGRESSION:
                out.append("  ✗ regression: ").append(verdict.avoidable().getAsLong())
                        .append(" B/row exceeds the baselined allowance of ")
                        .append(verdict.allowed().getAsLong()).append('\n');
                return;
            case GROWN_SINCE_BASELINE:
                out.append("  ✗ grown since baseline: appended columns push waste past the allowance of ")
                        .append(verdict.allowed().getAsLong())
                        .append(" — reorder them in the appending migration, or accept ")
                        .append(t.name()).append('\n');
                return;
            case MODIFIED_SINCE_BASELINE:
                out.append("  ✗ modified since baseline: the allowance expired — meet fail-over or re-accept ")
                        .append(t.name()).append('\n');
                return;
            case RATCHET_OPPORTUNITY:
                out.append("  ↓ ratchet: allowance ").append(verdict.allowed().getAsLong())
                        .append(" can tighten to ").append(verdict.avoidable().getAsLong())
                        .append(" — accept ").append(t.name()).append('\n');
                return;
            case PASS:
            case NEW_VIOLATION:
            case INCOMPLETE:
        }
    }

    private static String zeroAvoidableDetail(TableReport t) {
        if (t.current().padding() == 0) {
            return "optimal: zero padding";
        }
        switch (t.tier()) {
            case EXACT:
                return t.current().padding()
                        + " B padding but footprint unchanged (MAXALIGN rounding) — nothing to gain";
            case ESTIMATE:
                return t.current().padding() + " B scenario padding, none avoidable by reordering";
            case UNKNOWN:
                return "columns not fully known";
        }
        throw new IllegalStateException("unreachable");
    }

    private static String statsLine(OrderStats stats) {
        if (stats.footprint().isPresent() && stats.rowsPerPage().isPresent()) {
            return stats.padding() + " B padding, " + stats.footprint().getAsLong() + " B/row footprint, "
                    + stats.rowsPerPage().getAsLong() + " rows/8kB page";
        }
        return stats.padding() + " B padding/row (long-form scenario)";
    }

    private static void renderFlags(StringBuilder out, TableReport t) {
        if (t.incomplete()) {
            out.append("  ⚠ incomplete: a statement affecting this table was skipped or not expanded\n");
        }
        if (!t.assumedTypes().isEmpty()) {
            out.append("  ⚠ assumed varlena/int-aligned (teach via assumeTypes): ")
                    .append(String.join(", ", t.assumedTypes())).append('\n');
        }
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
