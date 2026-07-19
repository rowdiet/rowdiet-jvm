package dev.rowdiet;

import java.util.OptionalLong;

/**
 * One table's gate verdict. {@code avoidable} is carried by every non-pass verdict;
 * {@code allowed} (the baselined allowance that applied) by regression, grown-since-baseline,
 * and ratchet-opportunity.
 */
public final class TableVerdict {
    private final GateVerdict verdict;
    private final Long avoidable;
    private final Long allowed;

    public TableVerdict(GateVerdict verdict, Long avoidable, Long allowed) {
        this.verdict = verdict;
        this.avoidable = avoidable;
        this.allowed = allowed;
    }

    public GateVerdict verdict() {
        return verdict;
    }

    public OptionalLong avoidable() {
        return avoidable == null ? OptionalLong.empty() : OptionalLong.of(avoidable);
    }

    public OptionalLong allowed() {
        return allowed == null ? OptionalLong.empty() : OptionalLong.of(allowed);
    }
}
