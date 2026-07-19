package dev.rowdiet.gradle

import dev.rowdiet.Rowdiet
import dev.rowdiet.SqlSource
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/** Shared collection: version-ordered sources named relative to the project root when possible. */
internal object MigrationSources {
    fun read(root: Path, migrationDirs: Iterable<File>): List<SqlSource> = migrationDirs
        .filter(File::isDirectory)
        .flatMap { dir -> Rowdiet.collectSqlFiles(dir.toPath()).map { file -> readSource(root, file) } }

    private fun readSource(root: Path, file: Path): SqlSource {
        val name = if (file.startsWith(root)) root.relativize(file) else file
        val sql = String(Files.readAllBytes(file), StandardCharsets.UTF_8)
        return SqlSource(name.toString().replace(file.fileSystem.separator, "/"), sql)
    }
}
