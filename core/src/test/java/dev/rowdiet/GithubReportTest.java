package dev.rowdiet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class GithubReportTest {
    private static final String WASTEFUL_SIGNATURE = "f1c,f8d,f1c,f8d";
    private static final String WASTEFUL_DDL = "CREATE TABLE wasteful_layout (enabled boolean, id bigint NOT NULL,"
            + " priority boolean, created_at timestamptz);";

    private static Analysis analyze(String name, String sql, RowdietConfig config) {
        return Rowdiet.analyzeSources(List.of(new SqlSource(name, sql)), config);
    }

    private static RowdietConfig gated() {
        return RowdietConfig.builder().failOver(0).build();
    }

    @Test
    void newViolationRendersAsErrorWithCliMessageShape() {
        GithubReport.Output output = GithubReport.render(analyze("V1__init.sql", WASTEFUL_DDL, gated()), "", 10);
        assertEquals(
                List.of("::error file=V1__init.sql,line=1,title=rowdiet::table wasteful_layout:"
                        + " 8 B/row avoidable (exact — fixed-width only) — suggested order:"
                        + " id, created_at, enabled, priority"),
                output.commands());
        assertEquals(0, output.dropped());
    }

    @Test
    void baselinedDebtStaysAWarningAndRegressionsEscalate() {
        Baseline frozen = Baseline.parse("{\"rowdiet\":\"t\",\"fail_over\":0,\"tables\":"
                + "{\"wasteful_layout\":{\"bytes\":8,\"layout\":\"" + WASTEFUL_SIGNATURE + "\"}}}");
        RowdietConfig frozenConfig = RowdietConfig.builder().failOver(0).baseline(frozen).build();
        GithubReport.Output accepted = GithubReport.render(analyze("V1__init.sql", WASTEFUL_DDL, frozenConfig), "", 10);
        assertTrue(accepted.commands().get(0).startsWith("::warning file=V1__init.sql,line=1,title=rowdiet::"));
        Baseline tightened = Baseline.parse("{\"rowdiet\":\"t\",\"fail_over\":0,\"tables\":"
                + "{\"wasteful_layout\":{\"bytes\":7,\"layout\":\"" + WASTEFUL_SIGNATURE + "\"}}}");
        RowdietConfig regressedConfig = RowdietConfig.builder().failOver(0).baseline(tightened).build();
        GithubReport.Output regressed =
                GithubReport.render(analyze("V1__init.sql", WASTEFUL_DDL, regressedConfig), "", 10);
        assertTrue(regressed.commands().get(0).startsWith("::error file=V1__init.sql,line=1,"
                + "title=rowdiet regression::"));
    }

    @Test
    void notesRenderAsWarningsAndPropertiesAreEscaped() {
        Analysis analysis = analyze("dir,x:y.sql", "CREATE TABLE broken (id bigint,;", gated());
        String command = GithubReport.render(analysis, "", 10).commands().get(0);
        assertTrue(command.startsWith("::warning file=dir%2Cx%3Ay.sql,line=1,title=rowdiet skipped::"));
        assertTrue(command.contains("statement skipped"));
    }

    @Test
    void pathPrefixMakesOriginsRepoRelative() {
        GithubReport.Output output =
                GithubReport.render(analyze("V1__init.sql", WASTEFUL_DDL, gated()), "services/app/", 10);
        assertTrue(output.commands().get(0).contains("file=services/app/V1__init.sql,line=1"));
        assertTrue(output.summaryMarkdown().contains("`services/app/V1__init.sql:1`"));
    }

    @Test
    void budgetTruncatesCommandsButNeverTheSummary() {
        StringBuilder ddl = new StringBuilder();
        for (int i = 1; i <= 12; i++) {
            ddl.append("CREATE TABLE waste_").append(String.format("%02d", i))
                    .append(" (a boolean, b bigint NOT NULL, c boolean, d timestamptz);\n");
        }
        GithubReport.Output output = GithubReport.render(analyze("V1__init.sql", ddl.toString(), gated()), "", 10);
        assertEquals(10, output.commands().size());
        assertEquals(2, output.dropped());
        assertTrue(output.summaryMarkdown().contains("`waste_11`"));
        assertTrue(output.summaryMarkdown().contains("`waste_12`"));
    }

    @Test
    void orphanedEntriesBecomeFilelessWarnings() {
        Baseline withGhost = Baseline.parse("{\"rowdiet\":\"t\",\"fail_over\":0,\"tables\":"
                + "{\"ghost\":{\"bytes\":4,\"layout\":\"f8d\"}}}");
        RowdietConfig config = RowdietConfig.builder().failOver(0).baseline(withGhost).build();
        Analysis analysis = analyze("V1__init.sql", "CREATE TABLE t (id bigint NOT NULL);", config);
        List<String> commands = GithubReport.render(analysis, "", 10).commands();
        assertEquals(
                List.of("::warning title=rowdiet baseline::orphaned baseline entries (no matching table): ghost"),
                commands);
    }

    @Test
    void summaryCarriesTheVerdictTableAndFailLine() {
        String summary = GithubReport.render(analyze("V1__init.sql", WASTEFUL_DDL, gated()), "", 10)
                .summaryMarkdown();
        assertTrue(summary.startsWith("### rowdiet\n"));
        assertTrue(summary.contains("**FAIL: 1 table(s) over the fail-over gate**"));
        assertTrue(summary.contains("| `wasteful_layout` | new violation | 8 | — | `V1__init.sql:1` |"));
    }

    @Test
    void summaryListsAPartlyKnownTableAsIncomplete() {
        String ddl = "CREATE TABLE partly_known (a boolean, b bigint NOT NULL);\n"
                + "DO $$ BEGIN ALTER TABLE partly_known ADD COLUMN c int; END $$;";
        String summary = GithubReport.render(analyze("V1__init.sql", ddl, gated()), "", 10).summaryMarkdown();
        assertTrue(summary.contains("| `partly_known` | incomplete | 0 | — | `V1__init.sql:1` |"), summary);
    }

    @Test
    void escapingMatchesTheToolkitRules() {
        assertEquals("a%25b%0Dc%0Ad", GithubReport.escapeData("a%b\rc\nd"));
        assertEquals("a%3Ab%2Cc%25d", GithubReport.escapeProperty("a:b,c%d"));
    }

    @Test
    void messagesAreCappedAt4000BytesOnACharBoundary() {
        StringBuilder ascii = new StringBuilder();
        for (int i = 0; i < 5000; i++) {
            ascii.append('x');
        }
        assertEquals(4000, GithubReport.cap(ascii.toString()).length());
        StringBuilder multibyte = new StringBuilder();
        for (int i = 0; i < 3000; i++) {
            multibyte.append('é'); // é = 2 UTF-8 bytes
        }
        String capped = GithubReport.cap(multibyte.toString());
        assertTrue(capped.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 4000);
        assertEquals(2000, capped.length());
    }

}
