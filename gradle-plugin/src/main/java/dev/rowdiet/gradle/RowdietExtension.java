package dev.rowdiet.gradle;

import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;

/** The block {@code rowdiet { }} of a build script. */
public abstract class RowdietExtension {
    /**
     * The folders with the migrations. The {@code *.sql} files in and below them form one sequence of versions. A
     * folder without any fails the check. Convention: {@code src/main/resources/db/migration}, which may be missing.
     */
    public abstract ConfigurableFileCollection getMigrationDirs();

    /**
     * Check only the migrations after this version, for example {@code "133"}. The others have run already, so their
     * column order is settled. Not set by default: every migration is checked.
     */
    public abstract Property<String> getAfter();

    /**
     * Teaches unknown column types, keyed by type name: {@code varlena:ALIGN} or {@code fixed:LEN:ALIGN} (align
     * {@code c|s|i|d}).
     */
    public abstract MapProperty<String, String> getAssumeTypes();

    /** Where the analysis is written as JSON. Convention: {@code build/reports/rowdiet/rowdiet.json}. */
    public abstract RegularFileProperty getReportFile();
}
