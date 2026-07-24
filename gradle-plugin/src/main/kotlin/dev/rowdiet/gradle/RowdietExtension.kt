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

    /**
     * GitHub Actions output: `auto` (convention — emit workflow-command annotations and a job
     * summary when `GITHUB_ACTIONS=true`), `on`, or `off`. Annotations are budgeted to the
     * runner's 10-per-severity-per-step cap; the job summary always carries the full report.
     */
    abstract val githubOutput: Property<String>

    /**
     * Gate on degraded analysis: when true, skipped statements or incomplete tables fail
     * `rowdietCheck` instead of only warning. Convention: false. Worth enabling under the
     * pg-exact backend, where skips indicate real problems rather than parser gaps.
     */
    abstract val failOnDegraded: Property<Boolean>
}
