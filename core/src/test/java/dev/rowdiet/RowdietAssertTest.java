package dev.rowdiet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RowdietAssertTest {
    private static final Path FIXTURES = Path.of("src", "test", "resources", "fixtures");

    @Test
    void passesOnACleanDirectory() {
        RowdietAssert.noAvoidablePadding(FIXTURES.resolve("optimal"));
    }

    @Test
    void failsWithTheReport() {
        AssertionError error = assertThrows(
                AssertionError.class, () -> RowdietAssert.noAvoidablePadding(FIXTURES.resolve("wasteful")));
        String file = FIXTURES.resolve("wasteful/V1__init.sql").toString().replace('\\', '/');
        assertEquals(
                file + ":1: account wastes about 14 bytes per row\n"
                        + "    fix: move id, created_at above enabled\n"
                        + "\n"
                        + "Postgres pads columns to align them, so their order changes the size of the rows"
                        + " (https://rowdiet.dev). Reordering is free until the migration has run in production.\n"
                        + "To keep an order, add a comment to the statement: -- rowdiet:ignore <reason>\n"
                        + "If these migrations have run in production already, leave them out:"
                        + " RowdietConfig.builder().after(\"1\")\n",
                error.getMessage());
    }

    @Test
    void failsWhenATableCannotBeRead(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("V1.sql"), "CREATE TABLE ${schema}.account (enabled boolean, id bigint);");
        AssertionError error =
                assertThrows(AssertionError.class, () -> RowdietAssert.noAvoidablePadding(dir));
        assertTrue(error.getMessage().contains("V1.sql:1: warning: table ${schema}.account is not checked"),
                error.getMessage());
        assertTrue(
                error.getMessage().endsWith("\nTo accept a warning, add a comment to the statement:"
                        + " -- rowdiet:ignore <reason>\nIf these migrations have run in production already,"
                        + " leave them out: RowdietConfig.builder().after(\"1\")\n"),
                error.getMessage());
        Files.writeString(dir.resolve("V2.sql"), "CREATE TABLE optimal (id bigint);");
        RowdietAssert.noAvoidablePadding(RowdietConfig.builder().after("1").build(), dir);
    }

    @Test
    void takesOptions() {
        RowdietAssert.noAvoidablePadding(
                RowdietConfig.builder().after("1").build(), FIXTURES.resolve("wasteful"));
    }
}
