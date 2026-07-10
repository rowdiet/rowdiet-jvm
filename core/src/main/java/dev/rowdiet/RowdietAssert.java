package dev.rowdiet;

import java.nio.file.Path;
import java.util.Arrays;

/**
 * The three-line JUnit guard:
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

    /** Fails when any non-ignored table has avoidable padding ({@code failOver} 0). */
    public static void noAvoidablePadding(Path... migrationDirs) {
        noAvoidablePadding(RowdietConfig.defaults(), migrationDirs);
    }

    /**
     * Same gate with options: {@code assumeTypes} teaches unknown types; a {@code failOver} set on
     * the config replaces the default gate of 0.
     */
    public static void noAvoidablePadding(RowdietConfig config, Path... migrationDirs) {
        RowdietConfig effective = config.failOver().isPresent() ? config : config.withFailOver(0L);
        Analysis analysis = Rowdiet.analyze(Arrays.asList(migrationDirs), effective);
        if (analysis.gateExceeded()) {
            long limit = effective.failOver().getAsLong();
            long tripped = analysis.tables().stream()
                    .filter(t -> !t.ignored() && t.avoidableBytesPerRow() > limit)
                    .count();
            throw new AssertionError("rowdiet: " + tripped + " table(s) above the " + limit
                    + " B/row avoidable-padding gate\n\n" + TextReport.render(analysis));
        }
    }
}
