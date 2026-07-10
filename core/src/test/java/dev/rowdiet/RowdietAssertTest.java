package dev.rowdiet;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class RowdietAssertTest {
    private static final Path FIXTURES = Path.of("src", "test", "resources", "fixtures");

    @Test
    void passesOnOptimalDirectory() {
        RowdietAssert.noAvoidablePadding(FIXTURES.resolve("optimal"));
    }

    @Test
    void failsOnWastefulDirectoryWithReadableReport() {
        AssertionError error = assertThrows(
                AssertionError.class,
                () -> RowdietAssert.noAvoidablePadding(FIXTURES.resolve("wasteful")));
        assertTrue(error.getMessage().contains("1 table(s) above the 0 B/row avoidable-padding gate"));
        assertTrue(error.getMessage().contains("wasteful_layout"));
        assertTrue(error.getMessage().contains("8 B/row avoidable"));
        assertTrue(error.getMessage().contains("order    : id, created_at, enabled, priority"));
    }

    @Test
    void respectsConfiguredAssumeTypes() {
        RowdietAssert.noAvoidablePadding(
                RowdietConfig.builder().assumeType("vector", "fixed:16:d").build(),
                FIXTURES.resolve("assumed"));
    }

    @Test
    void respectsConfiguredFailOver() {
        RowdietAssert.noAvoidablePadding(RowdietConfig.builder().failOver(8).build(), FIXTURES.resolve("wasteful"));
        assertThrows(
                AssertionError.class,
                () -> RowdietAssert.noAvoidablePadding(
                        RowdietConfig.builder().failOver(7).build(),
                        FIXTURES.resolve("wasteful")));
    }
}
