package dev.rowdiet;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The gate outcome: one verdict per non-ignored table (name-sorted, as emitted), plus baseline
 * bookkeeping — {@code orphaned} entries with no matching table, and {@code expired} entries
 * whose table's layout changed non-append while now meeting the gate.
 */
public final class GateResult {
    private final boolean exceeded;
    private final Map<String, TableVerdict> verdicts;
    private final List<String> orphaned;
    private final List<String> expired;
    private final long skippedStatements;
    private final long incompleteTables;

    public GateResult(boolean exceeded, Map<String, TableVerdict> verdicts, List<String> orphaned,
                      List<String> expired, long skippedStatements, long incompleteTables) {
        this.exceeded = exceeded;
        this.verdicts = Collections.unmodifiableMap(new LinkedHashMap<>(verdicts));
        this.orphaned = List.copyOf(orphaned);
        this.expired = List.copyOf(expired);
        this.skippedStatements = skippedStatements;
        this.incompleteTables = incompleteTables;
    }

    public boolean exceeded() {
        return exceeded;
    }

    public Map<String, TableVerdict> verdicts() {
        return verdicts;
    }

    public List<String> orphaned() {
        return orphaned;
    }

    public List<String> expired() {
        return expired;
    }

    public long count(GateVerdict kind) {
        return verdicts.values().stream().filter(v -> v.verdict() == kind).count();
    }

    /** Statements the parser skipped — analysis coverage lost, gated when {@code failOnDegraded}. */
    public long skippedStatements() {
        return skippedStatements;
    }

    /** Tables with skipped or unexpanded statements — numbers may be partial. */
    public long incompleteTables() {
        return incompleteTables;
    }

    /** True when analysis coverage degraded (skipped statements or incomplete tables). */
    public boolean degraded() {
        return skippedStatements > 0 || incompleteTables > 0;
    }
}
