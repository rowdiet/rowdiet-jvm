package dev.rowdiet;

import java.util.OptionalLong;

/**
 * Layout numbers for one column order. {@code footprint} and {@code rowsPerPage} are present only
 * for {@link Tier#EXACT} tables; estimate-tier padding is a long-form-scenario number.
 */
public final class OrderStats {
    private final long padding;
    private final Long footprint;
    private final Long rowsPerPage;

    public OrderStats(long padding, Long footprint, Long rowsPerPage) {
        this.padding = padding;
        this.footprint = footprint;
        this.rowsPerPage = rowsPerPage;
    }

    public long padding() {
        return padding;
    }

    public OptionalLong footprint() {
        return footprint == null ? OptionalLong.empty() : OptionalLong.of(footprint);
    }

    public OptionalLong rowsPerPage() {
        return rowsPerPage == null ? OptionalLong.empty() : OptionalLong.of(rowsPerPage);
    }
}
