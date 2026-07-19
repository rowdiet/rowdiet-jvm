package dev.rowdiet.gradle

import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property

/** `rowdiet { }` build-script DSL. */
abstract class RowdietExtension {
    /**
     * Migration directories, each walked recursively for `*.sql` in Flyway version order.
     * Convention: `src/main/resources/db/migration`.
     */
    abstract val migrationDirs: ConfigurableFileCollection

    /**
     * Gate threshold in avoidable bytes per row: `rowdietCheck` fails when any non-ignored table
     * is strictly above it. Convention: 0 (any avoidable padding fails).
     */
    abstract val failOver: Property<Int>

    /**
     * Teaches unknown column types, keyed by type name; values use the CLI spec syntax
     * `varlena:ALIGN` or `fixed:LEN:ALIGN` (align `c|s|i|d`).
     */
    abstract val assumeTypes: MapProperty<String, String>

    /**
     * Where the raw analysis JSON is written (the CLI's `--format json` envelope).
     * Convention: `build/reports/rowdiet/rowdiet.json`.
     */
    abstract val reportFile: RegularFileProperty

    /**
     * Parser backend: `sqlparser` (embedded, convention) or `pg-exact` (the real PostgreSQL
     * grammar — slower, parses everything; needs `dev.rowdiet:rowdiet-jvm-pgexact` on the build
     * classpath).
     */
    abstract val parser: Property<String>

    /**
     * The committed freeze-known-debt file. Convention: `rowdiet-baseline.json` in the project
     * directory — picked up by `rowdietCheck` when it exists, written by `rowdietBaseline`.
     */
    abstract val baselineFile: RegularFileProperty
}
