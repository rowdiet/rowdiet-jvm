package dev.rowdiet;

import java.util.List;

/** Analysis of one folded table (its CREATE plus every ALTER that touched it). */
public final class TableReport {
    private final String name;
    private final String display;
    private final Origin origin;
    private final List<Origin> alteredIn;
    private final boolean ignored;
    private final boolean incomplete;
    private final Tier tier;
    private final int natts;
    private final boolean anyNullable;
    private final List<ColumnReport> columns;
    private final OrderStats current;
    private final OrderStats suggested;
    private final List<String> suggestedOrder;
    private final long avoidableBytesPerRow;
    private final List<String> assumedTypes;
    private final String layoutSignature;
    private final long droppedColumns;

    public TableReport(String name, String display, Origin origin, List<Origin> alteredIn, boolean ignored,
                       boolean incomplete, Tier tier, int natts, boolean anyNullable, List<ColumnReport> columns,
                       OrderStats current, OrderStats suggested, List<String> suggestedOrder,
                       long avoidableBytesPerRow, List<String> assumedTypes, String layoutSignature,
                       long droppedColumns) {
        this.name = name;
        this.display = display;
        this.origin = origin;
        this.alteredIn = List.copyOf(alteredIn);
        this.ignored = ignored;
        this.incomplete = incomplete;
        this.tier = tier;
        this.natts = natts;
        this.anyNullable = anyNullable;
        this.columns = List.copyOf(columns);
        this.current = current;
        this.suggested = suggested;
        this.suggestedOrder = List.copyOf(suggestedOrder);
        this.avoidableBytesPerRow = avoidableBytesPerRow;
        this.assumedTypes = List.copyOf(assumedTypes);
        this.layoutSignature = layoutSignature;
        this.droppedColumns = droppedColumns;
    }

    /** The fold key — lowercased unless quoted, backend-identical; baselines and verdicts key on it. */
    public String name() {
        return name;
    }

    /** The as-written spelling (backend-dependent, cosmetic). */
    public String display() {
        return display;
    }

    public Origin origin() {
        return origin;
    }

    public List<Origin> alteredIn() {
        return alteredIn;
    }

    /** Excluded from gating via a {@code rowdiet:ignore} comment. */
    public boolean ignored() {
        return ignored;
    }

    /** A statement affecting this table was skipped or not expanded; numbers may be partial. */
    public boolean incomplete() {
        return incomplete;
    }

    public Tier tier() {
        return tier;
    }

    public int natts() {
        return natts;
    }

    public boolean anyNullable() {
        return anyNullable;
    }

    public List<ColumnReport> columns() {
        return columns;
    }

    public OrderStats current() {
        return current;
    }

    public OrderStats suggested() {
        return suggested;
    }

    public List<String> suggestedOrder() {
        return suggestedOrder;
    }

    public long avoidableBytesPerRow() {
        return avoidableBytesPerRow;
    }

    public List<String> assumedTypes() {
        return assumedTypes;
    }

    /**
     * Canonical string over the ordered resolved column kinds ({@code f{len}{align}} fixed,
     * {@code v{align}} varlena, {@code p} suffix when proven short; comma-joined). Baseline
     * allowances are pinned to it.
     */
    public String layoutSignature() {
        return layoutSignature;
    }

    /** Columns dropped along the fold; they still occupy null-bitmap bits in exact footprints. */
    public long droppedColumns() {
        return droppedColumns;
    }
}
