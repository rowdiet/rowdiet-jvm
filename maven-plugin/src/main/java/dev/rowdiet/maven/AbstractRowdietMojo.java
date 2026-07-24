package dev.rowdiet.maven;

import dev.rowdiet.Rowdiet;
import dev.rowdiet.RowdietConfig;
import dev.rowdiet.SqlSource;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.maven.plugin.AbstractMojo;

/**
 * Shared parameters and collection for the rowdiet mojos. Parameter injection comes from the
 * hand-written {@code META-INF/maven/plugin.xml}; relative {@code migrationDirs} entries are
 * resolved against {@code basedir} here because Maven's path translation only covers top-level
 * {@code File} parameters, not list elements.
 */
public abstract class AbstractRowdietMojo extends AbstractMojo {
    protected File basedir;
    protected List<File> migrationDirs;
    protected int failOver;
    protected Map<String, String> assumeTypes;
    protected String parser;
    protected File baselineFile;

    protected final List<SqlSource> collectSources() {
        return Rowdiet.collectSources(basedir.toPath(), migrationDirPaths());
    }

    protected final List<Path> migrationDirPaths() {
        if (migrationDirs == null || migrationDirs.isEmpty()) {
            return List.of(basedir.toPath().resolve("src/main/resources/db/migration"));
        }
        List<Path> dirs = new ArrayList<>();
        for (File dir : migrationDirs) {
            dirs.add(dir.isAbsolute() ? dir.toPath() : basedir.toPath().resolve(dir.getPath()));
        }
        return dirs;
    }

    protected final RowdietConfig.Builder configBuilder() {
        RowdietConfig.Builder builder = RowdietConfig.builder().failOver(failOver).parser(parser);
        if (assumeTypes != null) {
            builder.assumeTypes(assumeTypes);
        }
        return builder;
    }
}
