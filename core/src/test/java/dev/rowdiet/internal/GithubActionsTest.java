package dev.rowdiet.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rowdiet.Analysis;
import dev.rowdiet.Rowdiet;
import dev.rowdiet.RowdietConfig;
import dev.rowdiet.SqlSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GithubActionsTest {
    private static Analysis analyze(String migration) {
        return Rowdiet.analyzeSources(List.of(new SqlSource("db/V1.sql", migration)), RowdietConfig.defaults());
    }

    @Test
    void commandsHoldTheFindingsAndTheWarnings() {
        Analysis analysis = analyze("CREATE TABLE t (a boolean, b bigint, c boolean, d bigint);\n"
                + "CREATE TABLE u (e wat_type);");
        List<String> commands = GithubActions.commands(analysis);
        assertEquals(2, commands.size(), analysis.github());
        assertEquals(
                "::error file=db/V1.sql,line=1,title=rowdiet::db/V1.sql:1: t wastes about 8 bytes per row"
                        + "%0A    fix: move c above b",
                commands.get(0).substring(0, commands.get(0).indexOf("%0APostgres pads")));
        assertTrue(commands.get(1).startsWith("::warning file=db/V1.sql,line=2,title=rowdiet::"), commands.get(1));
        assertEquals(List.of(), GithubActions.commands(analyze("CREATE TABLE t (a bigint);")));
    }

    @Test
    void pathsStartAtTheCheckout(@TempDir Path checkout, @TempDir Path elsewhere) throws IOException {
        Path project = Files.createDirectories(checkout.resolve("services/app"));
        assertEquals(checkout, GithubActions.checkoutRoot(project, checkout.toString()));
        assertEquals(project, GithubActions.checkoutRoot(project, elsewhere.toString()));
        assertEquals(project, GithubActions.checkoutRoot(project, ""));
        assertEquals(project, GithubActions.checkoutRoot(project, null));
    }
}
