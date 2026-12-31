package dev.rowdiet.internal;

import dev.rowdiet.RowdietException;
import dev.rowdiet.SqlSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Finds the files that rowdiet reads in a folder. The module puts them in the order of their versions. */
public final class MigrationFiles {
    private MigrationFiles() {
    }

    /**
     * The files in and below these folders, each one once. Their names start at {@code root}, and those that lie
     * elsewhere keep the path as given. GitHub finds a file by its path in the checkout, so there the names start at
     * {@code githubWorkspace}, unless it is null, empty or somewhere else.
     */
    public static List<SqlSource> read(List<Path> dirs, Path root, String githubWorkspace) {
        if (dirs.isEmpty()) {
            throw new RowdietException("no migration directory is given");
        }
        Path canonicalRoot = canonical(root);
        if (githubWorkspace != null && !githubWorkspace.isEmpty()) {
            Path checkout = canonical(Paths.get(githubWorkspace));
            canonicalRoot = canonicalRoot.startsWith(checkout) ? checkout : canonicalRoot;
        }
        Set<Path> seen = new HashSet<>();
        List<SqlSource> sources = new ArrayList<>();
        for (Path dir : dirs) {
            if (!Files.isDirectory(dir)) {
                throw new RowdietException("not a directory: " + dir);
            }
            List<Path> files = below(dir);
            if (files.isEmpty()) {
                throw new RowdietException("no .sql files in " + dir);
            }
            Path canonicalDir = canonical(dir);
            for (Path relative : files) {
                Path file = dir.resolve(relative);
                if (seen.add(canonical(file))) {
                    Path inside = canonicalDir.resolve(relative);
                    sources.add(source(
                            inside.startsWith(canonicalRoot) ? canonicalRoot.relativize(inside) : file, file));
                }
            }
        }
        return sources;
    }

    /** Whether the folder is there and holds migrations. */
    public static boolean areIn(Path dir) {
        return Files.isDirectory(dir) && !below(dir).isEmpty();
    }

    /**
     * The {@code *.sql} files below {@code dir}, as paths from there, in the order in which the command reads them. Like
     * the command, this leaves out entries that start with a dot, and does not follow links to other folders.
     */
    static List<Path> below(Path dir) {
        List<Path> files = new ArrayList<>();
        try {
            walk(dir.toRealPath(), files);
        } catch (IOException e) {
            throw new RowdietException("cannot read " + dir + ": " + e, e);
        }
        files.sort(Comparator.comparing(file -> file.toString().replace(file.getFileSystem().getSeparator(), "\0")));
        return files;
    }

    private static void walk(Path start, List<Path> files) throws IOException {
        Files.walkFileTree(start, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path subdir, BasicFileAttributes attrs) {
                return !subdir.equals(start) && isDotEntry(subdir)
                        ? FileVisitResult.SKIP_SUBTREE
                        : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (!isDotEntry(file) && hasSqlExtension(file.getFileName().toString())) {
                    files.add(start.relativize(file));
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static SqlSource source(Path name, Path file) {
        try {
            String sql = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            return new SqlSource(name.toString().replace(file.getFileSystem().getSeparator(), "/"), sql);
        } catch (IOException e) {
            throw new RowdietException("cannot read " + file + ": " + e, e);
        }
    }

    /** The path without symlinks, as far as it exists. */
    static Path canonical(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException notResolvable) {
            return path.toAbsolutePath().normalize();
        }
    }

    private static boolean isDotEntry(Path path) {
        Path name = path.getFileName();
        return name != null && name.toString().startsWith(".");
    }

    public static boolean hasSqlExtension(String name) {
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || name.length() != dot + 4) {
            return false;
        }
        // ASCII-only, mirroring Rust's eq_ignore_ascii_case; regionMatches(true, …) would fold
        // non-ASCII (e.g. U+017F ſ → 'S') and over-collect files the CLI ignores.
        return asciiSqlChar(name.charAt(dot + 1), 's') && asciiSqlChar(name.charAt(dot + 2), 'q')
                && asciiSqlChar(name.charAt(dot + 3), 'l');
    }

    private static boolean asciiSqlChar(char actual, char lower) {
        return actual == lower || actual == Character.toUpperCase(lower);
    }
}
