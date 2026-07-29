package dev.rowdiet;

/** Per-table gate verdict kind; the failing four make {@link GateResult#exceeded()} true. */
public enum GateVerdict {
    PASS("pass"),
    NEW_VIOLATION("new_violation"),
    REGRESSION("regression"),
    GROWN_SINCE_BASELINE("grown_since_baseline"),
    MODIFIED_SINCE_BASELINE("modified_since_baseline"),
    RATCHET_OPPORTUNITY("ratchet_opportunity"),
    INCOMPLETE("incomplete");

    private final String jsonName;

    GateVerdict(String jsonName) {
        this.jsonName = jsonName;
    }

    public boolean failing() {
        switch (this) {
            case NEW_VIOLATION:
            case REGRESSION:
            case GROWN_SINCE_BASELINE:
            case MODIFIED_SINCE_BASELINE:
                return true;
            case PASS:
            case RATCHET_OPPORTUNITY:
            case INCOMPLETE:
                return false;
        }
        throw new IllegalStateException("unreachable");
    }

    public static GateVerdict fromJson(String value) {
        for (GateVerdict verdict : values()) {
            if (verdict.jsonName.equals(value)) {
                return verdict;
            }
        }
        throw new RowdietException("unknown gate verdict: " + value);
    }
}
