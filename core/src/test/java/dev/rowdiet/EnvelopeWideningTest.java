package dev.rowdiet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

/**
 * Guards the v0.1.4 envelope widening: {@code tier} gained {@code "unknown"} and the gate
 * {@code verdict} gained {@code "incomplete"}. A green corpus run does NOT exercise these — every
 * {@code LIKE} that expands lands {@code tier=estimate} — so the widened parser path can go entirely
 * untested end to end. Pin it here so the two new values are covered regardless of any fixture.
 */
class EnvelopeWideningTest {
    @Test
    void tierParsesUnknown() {
        assertEquals(Tier.UNKNOWN, Tier.fromJson("unknown"));
    }

    @Test
    void gateVerdictParsesIncompleteAndIsNonFailing() {
        assertEquals(GateVerdict.INCOMPLETE, GateVerdict.fromJson("incomplete"));
        assertFalse(GateVerdict.INCOMPLETE.failing(), "incomplete is non-failing by default");
    }
}
