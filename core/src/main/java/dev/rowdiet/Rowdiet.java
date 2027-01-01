package dev.rowdiet;

import dev.rowdiet.internal.MigrationFiles;
import dev.rowdiet.internal.WasmLint;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Objects;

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
        return analyzeSources(MigrationFiles.read(migrationDirs, Paths.get(""), null).sources(), config);
    }

    /**
     * Checks migrations in memory. Those with a version in their name are read in the order of the versions, and the
     * others behind them in the given order.
     */
    public static Analysis analyzeSources(List<SqlSource> sources, RowdietConfig config) {
        return Analysis.of(WasmLint.lint(InputJson.build(sources, config, null)));
    }

    /**
     * Moves the columns in the migrations after this version, which is the newest one that has run in production. With
     * {@code "none"} it takes all of them. Then it checks the result, which can still have findings, because some edits
     * need a person. It works in memory, and the caller writes what has changed.
     */
    public static Fixed fixSources(List<SqlSource> sources, RowdietConfig config, String fixAfter) {
        Objects.requireNonNull(fixAfter, "fixAfter");
        return Fixed.of(WasmLint.lint(InputJson.build(sources, config, fixAfter)));
    }
}
