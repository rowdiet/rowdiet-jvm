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
     * the config replaces the default gate of 0; a {@code baseline} freezes accepted debt so only
     * new tables and regressions fail.
     */
    public static void noAvoidablePadding(RowdietConfig config, Path... migrationDirs) {
        RowdietConfig effective = effectiveConfig(config);
        Analysis analysis = Rowdiet.analyze(Arrays.asList(migrationDirs), effective);
        if (analysis.gateExceeded()) {
            String summary = analysis.gate()
                    .map(TextReport::failureParts)
                    .orElse("avoidable padding above the gate");
            throw new AssertionError("rowdiet: " + summary + "\n\n" + TextReport.render(analysis));
        }
    }

    private static RowdietConfig effectiveConfig(RowdietConfig config) {
        if (config.failOver().isPresent() || config.baseline().isPresent()) {
            return config;
        }
        return config.withFailOver(0L);
    }
}
