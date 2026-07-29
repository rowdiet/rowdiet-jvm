package dev.rowdiet;

/**
 * Reporting confidence. {@code EXACT}: fixed-width columns only — byte-exact footprint deltas.
 * {@code ESTIMATE}: varlena columns present — long-form-scenario numbers, never guaranteed savings.
 * {@code UNKNOWN}: the table could not be fully modeled (unexpanded LIKE/INHERITS/typed table) — no
 * footprint, reported {@code incomplete} rather than a false-negative pass (rowdiet v0.1.4+).
 */
public enum Tier {
    EXACT("exact"),
    ESTIMATE("estimate"),
    UNKNOWN("unknown");

    private final String jsonName;

    Tier(String jsonName) {
        this.jsonName = jsonName;
    }

    public static Tier fromJson(String value) {
        for (Tier tier : values()) {
            if (tier.jsonName.equals(value)) {
                return tier;
            }
        }
        throw new RowdietException("unknown tier: " + value);
    }
}
