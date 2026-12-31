package dev.rowdiet;

import dev.rowdiet.internal.InputJson;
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

    /** Checks one migration directory with {@link RowdietConfig#defaults()}. */
    public static Analysis analyze(Path migrationDir) {
        return analyze(List.of(migrationDir), RowdietConfig.defaults());
    }

    /**
     * Checks the {@code *.sql} files in and below these directories. All of them form one sequence of versions. A
     * directory without any is an error, because a wrong path would otherwise pass forever.
     */
    public static Analysis analyze(List<Path> migrationDirs, RowdietConfig config) {
        return analyzeSources(MigrationFiles.read(Paths.get(""), migrationDirs), config);
    }

    /**
     * Checks migrations in memory. Those with a version in their name are read in the order of the versions, and the
     * others behind them in the given order.
     */
    public static Analysis analyzeSources(List<SqlSource> sources, RowdietConfig config) {
        return AnalysisJson.parse(WasmLint.lint(InputJson.build(sources, config)));
    }
}
