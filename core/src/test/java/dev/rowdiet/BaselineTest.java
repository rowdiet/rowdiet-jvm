package dev.rowdiet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;

/** Baseline semantics live in the module; these tests exercise the JVM mirror end to end. */
class BaselineTest {
    private static final String WASTEFUL_SIGNATURE = "f1c,f8d,f1c,f8d";
    private static final SqlSource WASTEFUL = new SqlSource(
            "V1__init.sql",
            "CREATE TABLE wasteful_layout (enabled boolean, id bigint NOT NULL,"
                    + " priority boolean, created_at timestamptz);");
    private static final SqlSource OPTIMAL = new SqlSource(
            "V1__init.sql",
            "CREATE TABLE optimal_layout (id bigint NOT NULL, created_at timestamptz NOT NULL,"
                    + " enabled boolean NOT NULL);");

    private static Baseline baseline(String tablesJson) {
        return Baseline.parse("{\"rowdiet\":\"test\",\"fail_over\":0,\"tables\":" + tablesJson + "}");
    }

    private static Analysis analyzeWasteful(Baseline baseline) {
        RowdietConfig config = RowdietConfig.builder().failOver(0).baseline(baseline).build();
        return Rowdiet.analyzeSources(List.of(WASTEFUL), config);
    }

    private static TableVerdict verdictOf(Analysis analysis, String table) {
        return analysis.gate().orElseThrow().verdicts().get(table);
    }

    @Test
    void layoutSignatureAndGateAreParsed() {
        Analysis analysis = Rowdiet.analyzeSources(List.of(WASTEFUL), RowdietConfig.builder().failOver(0).build());
        assertEquals(WASTEFUL_SIGNATURE, analysis.tables().get(0).layoutSignature());
        GateResult gate = analysis.gate().orElseThrow();
        assertTrue(gate.exceeded());
        TableVerdict verdict = gate.verdicts().get("wasteful_layout");
        assertEquals(GateVerdict.NEW_VIOLATION, verdict.verdict());
        assertEquals(OptionalLong.of(8), verdict.avoidable());
        assertFalse(verdict.allowed().isPresent());
    }

    @Test
    void frozenDebtPasses() {
        Analysis analysis = analyzeWasteful(
                baseline("{\"wasteful_layout\":{\"bytes\":8,\"layout\":\"" + WASTEFUL_SIGNATURE + "\"}}"));
        assertFalse(analysis.gateExceeded());
        assertEquals(GateVerdict.PASS, verdictOf(analysis, "wasteful_layout").verdict());
    }

    @Test
    void improvementIsARatchetOpportunity() {
        Analysis analysis = analyzeWasteful(
                baseline("{\"wasteful_layout\":{\"bytes\":10,\"layout\":\"" + WASTEFUL_SIGNATURE + "\"}}"));
        assertFalse(analysis.gateExceeded());
        TableVerdict verdict = verdictOf(analysis, "wasteful_layout");
        assertEquals(GateVerdict.RATCHET_OPPORTUNITY, verdict.verdict());
        assertEquals(OptionalLong.of(8), verdict.avoidable());
        assertEquals(OptionalLong.of(10), verdict.allowed());
        assertTrue(TextReport.render(analysis).contains("↓ ratchet: allowance 10 can tighten to 8"));
    }

    @Test
    void worseningPastTheAllowanceIsARegression() {
        Analysis analysis = analyzeWasteful(
                baseline("{\"wasteful_layout\":{\"bytes\":7,\"layout\":\"" + WASTEFUL_SIGNATURE + "\"}}"));
        assertTrue(analysis.gateExceeded());
        assertEquals(GateVerdict.REGRESSION, verdictOf(analysis, "wasteful_layout").verdict());
        String report = TextReport.render(analysis);
        assertTrue(report.contains("✗ regression: 8 B/row exceeds the baselined allowance of 7"));
        assertTrue(report.contains("FAIL: 1 regression(s) vs baseline"));
    }

    @Test
    void appendedColumnsKeepTheAllowanceButGateTheirOwnWaste() {
        Analysis analysis = analyzeWasteful(baseline("{\"wasteful_layout\":{\"bytes\":0,\"layout\":\"f1c,f8d\"}}"));
        assertTrue(analysis.gateExceeded());
        TableVerdict verdict = verdictOf(analysis, "wasteful_layout");
        assertEquals(GateVerdict.GROWN_SINCE_BASELINE, verdict.verdict());
        assertEquals(OptionalLong.of(0), verdict.allowed());
        assertTrue(TextReport.render(analysis).contains("✗ grown since baseline"));
    }

    @Test
    void nonPrefixLayoutChangeExpiresTheAllowance() {
        Analysis analysis = analyzeWasteful(baseline("{\"wasteful_layout\":{\"bytes\":8,\"layout\":\"f16c\"}}"));
        assertTrue(analysis.gateExceeded());
        assertEquals(GateVerdict.MODIFIED_SINCE_BASELINE, verdictOf(analysis, "wasteful_layout").verdict());
        assertTrue(TextReport.render(analysis).contains("✗ modified since baseline"));
    }

    @Test
    void expiredEntriesAreReportedWhenTheTableNowPasses() {
        RowdietConfig config = RowdietConfig.builder()
                .failOver(0)
                .baseline(baseline("{\"optimal_layout\":{\"bytes\":9,\"layout\":\"f16c\"}}"))
                .build();
        Analysis analysis = Rowdiet.analyzeSources(List.of(OPTIMAL), config);
        assertFalse(analysis.gateExceeded());
        GateResult gate = analysis.gate().orElseThrow();
        assertEquals(List.of("optimal_layout"), gate.expired());
        assertEquals(GateVerdict.PASS, gate.verdicts().get("optimal_layout").verdict());
        assertTrue(TextReport.render(analysis).contains("baseline: expired entries"));
    }

    @Test
    void orphanedEntriesAreReported() {
        Analysis analysis = analyzeWasteful(baseline(
                "{\"ghost\":{\"bytes\":4,\"layout\":\"f8d\"},"
                        + "\"wasteful_layout\":{\"bytes\":8,\"layout\":\"" + WASTEFUL_SIGNATURE + "\"}}"));
        assertEquals(List.of("ghost"), analysis.gate().orElseThrow().orphaned());
        assertTrue(TextReport.render(analysis).contains("baseline: orphaned entries (no matching table): ghost"));
    }

    @Test
    void baselineFailOverIsTheDefaultWhenNoExplicitOneIsGiven() {
        Baseline lenient = Baseline.parse("{\"rowdiet\":\"test\",\"fail_over\":8,\"tables\":{}}");
        Analysis analysis = Rowdiet.analyzeSources(
                List.of(WASTEFUL), RowdietConfig.builder().baseline(lenient).build());
        assertFalse(analysis.gateExceeded());
        assertEquals(OptionalLong.of(8), analysis.failOver());
    }

    @Test
    void tableKeysSerializeInUtf8ByteOrderLikeSerde() {
        // U+E000 (ee 80 80) sorts before U+1F4A9 (f0 9f 92 a9) in UTF-8/code-point order --
        // serde's BTreeMap order. Java's natural String order (UTF-16) inverts them via the
        // surrogate range, so a naive TreeMap diverges from the CLI's bytes for such keys.
        // Escapes, not literals, so source encoding cannot muddy the test.
        String bmp = "t_\ue000";
        String supplementary = "t_\ud83d\udca9";
        Baseline baseline = Baseline.parse("{\"rowdiet\":\"t\",\"fail_over\":0,\"tables\":{"
                + "\"" + supplementary + "\":{\"bytes\":4,\"layout\":\"f8d\"},"
                + "\"" + bmp + "\":{\"bytes\":4,\"layout\":\"f8d\"}}}");
        String json = baseline.toJson();
        assertTrue(json.indexOf(bmp) < json.indexOf(supplementary), json);
    }

    @Test
    void serializationIsByteIdenticalToTheCliFormat() {
        String cliWritten = "{\n"
                + "  \"rowdiet\": \"0.1.0\",\n"
                + "  \"fail_over\": 0,\n"
                + "  \"tables\": {\n"
                + "    \"wasteful_layout\": {\n"
                + "      \"bytes\": 8,\n"
                + "      \"layout\": \"f1c,f8d,f1c,f8d\"\n"
                + "    }\n"
                + "  }\n"
                + "}\n";
        assertEquals(cliWritten, Baseline.parse(cliWritten).toJson());
        String empty = "{\n  \"rowdiet\": \"0.1.0\",\n  \"fail_over\": 0,\n  \"tables\": {}\n}\n";
        assertEquals(empty, Baseline.parse(empty).toJson());
    }

    @Test
    void fromAnalysisRecordsOnlyTablesOverTheGate() {
        Analysis analysis = Rowdiet.analyzeSources(
                List.of(WASTEFUL, OPTIMAL), RowdietConfig.builder().failOver(0).build());
        Baseline generated = Baseline.fromAnalysis(analysis, 0);
        assertEquals(analysis.rowdietVersion(), generated.rowdietVersion());
        assertEquals(0, generated.failOver());
        assertEquals(1, generated.tables().size());
        Baseline.Entry entry = generated.tables().get("wasteful_layout");
        assertEquals(8, entry.bytes());
        assertEquals(WASTEFUL_SIGNATURE, entry.layout());
    }

    @Test
    void acceptRefreshesExactlyTheNamedEntries() {
        Analysis analysis = Rowdiet.analyzeSources(List.of(WASTEFUL), RowdietConfig.builder().failOver(0).build());
        Baseline stale = baseline(
                "{\"ghost\":{\"bytes\":4,\"layout\":\"f8d\"},"
                        + "\"wasteful_layout\":{\"bytes\":5,\"layout\":\"f16c\"}}");
        Baseline accepted = stale.accept(analysis, List.of("wasteful_layout"));
        assertEquals(8, accepted.tables().get("wasteful_layout").bytes());
        assertEquals(WASTEFUL_SIGNATURE, accepted.tables().get("wasteful_layout").layout());
        assertEquals(4, accepted.tables().get("ghost").bytes());
        assertEquals(analysis.rowdietVersion(), accepted.rowdietVersion());
    }

    @Test
    void acceptPrunesEntriesForTablesNowWithinTheGate() {
        Analysis analysis = Rowdiet.analyzeSources(List.of(WASTEFUL), RowdietConfig.defaults());
        Baseline lenient = Baseline.parse("{\"rowdiet\":\"test\",\"fail_over\":10,\"tables\":"
                + "{\"wasteful_layout\":{\"bytes\":12,\"layout\":\"f16c\"}}}");
        Baseline accepted = lenient.accept(analysis, List.of("wasteful_layout"));
        assertTrue(accepted.tables().isEmpty());
    }

    @Test
    void acceptMatchesTheDisplaySpellingAndKeysOnTheFoldKey() {
        Analysis analysis = Rowdiet.analyzeSources(
                List.of(new SqlSource(
                        "V1__init.sql",
                        "CREATE TABLE WastefulCamel (enabled boolean, id bigint NOT NULL,"
                                + " priority boolean, created_at timestamptz);")),
                RowdietConfig.builder().failOver(0).build());
        Baseline accepted = baseline("{}").accept(analysis, List.of("WastefulCamel"));
        assertEquals(1, accepted.tables().size());
        assertEquals(8, accepted.tables().get("wastefulcamel").bytes());
    }

    @Test
    void acceptingAnUnknownTableFails() {
        Analysis analysis = Rowdiet.analyzeSources(List.of(WASTEFUL), RowdietConfig.defaults());
        RowdietException e = assertThrows(
                RowdietException.class,
                () -> baseline("{}").accept(analysis, List.of("nope")));
        assertEquals("cannot accept `nope`: no such table in the analyzed DDL (or it is ignored)", e.getMessage());
    }
}
