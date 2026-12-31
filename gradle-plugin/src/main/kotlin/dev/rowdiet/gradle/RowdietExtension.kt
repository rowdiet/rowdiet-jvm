package dev.rowdiet.gradle

import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property

/** `rowdiet { }` build-script DSL. */
abstract class RowdietExtension {
    /**
     * The folders with the migrations. The `*.sql` files in and below them form one sequence of versions. A folder
     * without any fails the check. Convention: `src/main/resources/db/migration`, which may be missing.
     */
    abstract val migrationDirs: ConfigurableFileCollection

    /**
     * Check only the migrations after this version, for example `"133"`. The others have run already, so their column
     * order is settled. Not set by default: every migration is checked.
     */
    abstract val after: Property<String>

    /**
     * Teaches unknown column types, keyed by type name: `varlena:ALIGN` or `fixed:LEN:ALIGN`
     * (align `c|s|i|d`).
     */
    abstract val assumeTypes: MapProperty<String, String>

    /** Where the analysis is written as JSON. Convention: `build/reports/rowdiet/rowdiet.json`. */
    abstract val reportFile: RegularFileProperty
}
