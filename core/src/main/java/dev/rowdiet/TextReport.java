package dev.rowdiet;

/** Human-readable report, mirroring the CLI's default text output. */
public final class TextReport {
    private TextReport() {
    }

    public static String render(Analysis analysis) {
        StringBuilder out = new StringBuilder();
        for (TableReport table : analysis.tables()) {
            renderTable(out, table);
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
        analysis.failOver().ifPresent(limit -> {
            long tripped = analysis.tables().stream()
                    .filter(t -> !t.ignored() && t.avoidableBytesPerRow() > limit)
                    .count();
            if (tripped > 0) {
                out.append("FAIL: ").append(tripped).append(" table(s) above the fail-over ").append(limit)
                        .append(" B/row gate\n");
            }
        });
        return out.toString();
    }

    private static void renderTable(StringBuilder out, TableReport t) {
        if (t.ignored()) {
            out.append("∅ ").append(t.name()).append(" (").append(t.origin())
                    .append(") — ignored (rowdiet:ignore)\n");
            return;
        }
        if (t.natts() == 0) {
            out.append("◌ ").append(t.name()).append(" (").append(t.origin())
                    .append(") — no modeled columns — not analyzable\n");
            renderFlags(out, t);
            return;
        }
        if (t.avoidableBytesPerRow() == 0) {
            out.append("✓ ").append(t.name()).append(" (").append(t.origin()).append(") — ")
                    .append(zeroAvoidableDetail(t)).append(" [").append(tierLabel(t.tier())).append("]\n");
            renderFlags(out, t);
            return;
        }
        out.append("■ ").append(t.name()).append(" (").append(t.origin()).append(") — ").append(t.natts())
                .append(" columns — ").append(tierLabel(t.tier())).append('\n');
        out.append("  current  : ").append(statsLine(t.current())).append('\n');
        out.append("  suggested: ").append(statsLine(t.suggested())).append(" → ")
                .append(t.avoidableBytesPerRow()).append(" B/row avoidable\n");
        out.append("  order    : ").append(String.join(", ", t.suggestedOrder())).append('\n');
        renderFlags(out, t);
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
        }
        throw new IllegalStateException("unreachable");
    }
}
