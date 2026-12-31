package dev.rowdiet;

import java.nio.file.Path;
import java.util.Arrays;

/**
 * The check as a unit test:
 *
 * <pre>{@code
 * @Test
 * void migrationsHaveNoAvoidablePadding() {
 *     RowdietAssert.noAvoidablePadding(Path.of("src/main/resources/db/migration"));
 * }
 * }</pre>
 */
public final class RowdietAssert {
    private RowdietAssert() {
    }

    /**
     * Fails when a migration puts its columns in a wasteful order. It also fails when rowdiet cannot read a table or
     * does not know a type, because a passing test hides warnings. To accept a warning, add the comment
     * {@code -- rowdiet:ignore <reason>} to the statement, or describe the type with
     * {@link RowdietConfig#assumeTypes}.
     */
    public static void noAvoidablePadding(Path... migrationDirs) {
        noAvoidablePadding(RowdietConfig.defaults(), migrationDirs);
    }

    /** The same check with options, such as {@link RowdietConfig#after}. */
    public static void noAvoidablePadding(RowdietConfig config, Path... migrationDirs) {
        Analysis analysis = Rowdiet.analyze(Arrays.asList(migrationDirs), config);
        if (analysis.status() != Analysis.Status.CLEAN) {
            throw new AssertionError(analysis.text());
        }
    }
}
