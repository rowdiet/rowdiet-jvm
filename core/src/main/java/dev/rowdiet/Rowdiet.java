package dev.rowdiet;

import dev.rowdiet.internal.Backends;
import dev.rowdiet.internal.InputJson;
import dev.rowdiet.internal.MigrationFiles;
import dev.rowdiet.internal.ModelParser;
import dev.rowdiet.internal.WasmLint;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Entry point. Runs the embedded rowdiet wasm module (sqlparser backend, precompiled to JVM
 * classes) in-process — no native binaries, no database. Each call instantiates a fresh module,
 * so all methods are thread-safe.
 */
public final class Rowdiet {
    private Rowdiet() {
    }

    /** Analyzes one migration directory with {@link RowdietConfig#defaults()} (no gate). */
    public static Analysis analyze(Path migrationDir) {
        return analyze(List.of(migrationDir), RowdietConfig.defaults());
    }

    /**
     * Analyzes migration directories in the given order. Each directory is walked recursively for
     * {@code *.sql} files in Flyway version order (the CLI's semantics); source names in the
     * report are directory-relative.
     */
    public static Analysis analyze(List<Path> migrationDirs, RowdietConfig config) {
        List<SqlSource> sources = new ArrayList<>();
        for (Path dir : migrationDirs) {
            if (!Files.isDirectory(dir)) {
                throw new RowdietException("not a directory: " + dir);
            }
            for (Path file : collectSqlFiles(dir)) {
                sources.add(readSource(dir, file));
            }
        }
        return analyzeSources(sources, config);
    }

    /**
     * Build-tool collection: version-ordered sources from each existing directory (missing ones
     * are skipped, unlike {@link #analyze}), named relative to {@code namingRoot} when under it
     * (absolute otherwise), with {@code /} separators. This is what the Gradle and Maven
     * adapters feed to {@link #analyzeSources}.
     */
    public static List<SqlSource> collectSources(Path namingRoot, List<Path> migrationDirs) {
        List<SqlSource> sources = new ArrayList<>();
        for (Path dir : migrationDirs) {
            if (!Files.isDirectory(dir)) {
                continue;
            }
            for (Path file : collectSqlFiles(dir)) {
                Path name = file.startsWith(namingRoot) ? namingRoot.relativize(file) : file;
                byte[] bytes;
                try {
                    bytes = Files.readAllBytes(file);
                } catch (IOException e) {
                    throw new RowdietException(file + ": " + e.getMessage(), e);
                }
                sources.add(new SqlSource(
                        name.toString().replace(file.getFileSystem().getSeparator(), "/"),
                        new String(bytes, StandardCharsets.UTF_8)));
            }
        }
        return sources;
    }

    /** Analyzes in-memory sources in the given order (order matters: later DDL folds onto earlier). */
    public static Analysis analyzeSources(List<SqlSource> sources, RowdietConfig config) {
        return ModelParser.parse(lintJson(InputJson.build(sources, config), config.parser()));
    }

    /**
     * Whether this file name is one the engine collects: an ASCII {@code *.sql} extension,
     * case-insensitive. Adapters use this to fingerprint exactly the set that gets analyzed.
     */
    public static boolean isMigrationFileName(String fileName) {
        return MigrationFiles.hasSqlExtension(fileName);
    }

    /** All {@code *.sql} under {@code dir} (recursive), version-ordered exactly like the CLI. */
    public static List<Path> collectSqlFiles(Path dir) {
        try {
            return MigrationFiles.collect(dir);
        } catch (IOException e) {
            throw new RowdietException(dir + ": " + e.getMessage(), e);
        }
    }

    /**
     * Raw ABI escape hatch: input JSON in, the module's output JSON out (the CLI's
     * {@code --format json} envelope plus a {@code parser} field). Errors come back as
     * {@code {"error":"..."}} rather than an exception. Runs the embedded sqlparser backend.
     */
    public static String lintJson(String inputJson) {
        return lintJson(inputJson, RowdietConfig.PARSER_SQLPARSER);
    }

    /** Same escape hatch against a named backend ({@code sqlparser} or {@code pg-exact} add-on). */
    public static String lintJson(String inputJson, String parser) {
        return WasmLint.lint(inputJson, Backends.resolve(parser));
    }

    private static SqlSource readSource(Path dir, Path file) {
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(file);
        } catch (IOException e) {
            throw new RowdietException(file + ": " + e.getMessage(), e);
        }
        String name = dir.relativize(file).toString().replace(file.getFileSystem().getSeparator(), "/");
        return new SqlSource(name, new String(bytes, StandardCharsets.UTF_8));
    }
}
