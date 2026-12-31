package dev.rowdiet;

import dev.rowdiet.internal.MigrationFiles;
import dev.rowdiet.internal.WasmLint;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * Entry point. Runs a rowdiet wasm module, precompiled to JVM classes, in-process: no native
 * binaries, no database. Each call instantiates a fresh module, so all methods are thread-safe.
 */
public final class Rowdiet {
    private Rowdiet() {
    }

    /**
     * Checks the {@code *.sql} files in and below these directories. All of them form one sequence of versions. A
     * directory without any is an error, because a wrong path would otherwise pass forever.
     */
    public static Analysis analyze(List<Path> migrationDirs, RowdietConfig config) {
        return analyzeSources(MigrationFiles.read(migrationDirs, Paths.get(""), null), config);
    }

    /**
     * Checks migrations in memory. Those with a version in their name are read in the order of the versions, and the
     * others behind them in the given order.
     */
    public static Analysis analyzeSources(List<SqlSource> sources, RowdietConfig config) {
        return analyzeSources(sources, config, "RowdietConfig.defaults().after(\"{}\")");
    }

    /**
     * The same check for a build plugin. {@code afterSetting} is how its users write {@link RowdietConfig#after}, with
     * {@code {}} for the version. The report shows it.
     */
    public static Analysis analyzeSources(List<SqlSource> sources, RowdietConfig config, String afterSetting) {
        return Analysis.of(WasmLint.lint(InputJson.build(sources, config, afterSetting)));
    }
}
