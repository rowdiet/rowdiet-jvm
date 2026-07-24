package dev.rowdiet.internal;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;

/**
 * Port of rowdiet-core's file collection: all {@code *.sql} under a directory (recursive),
 * grouped by parent directory (byte order), version-ordered within each directory exactly like
 * {@code version.rs} — optional single {@code V/U/B} prefix (either case), digit segments split
 * on {@code _}/{@code .}, u64 segments, unversioned names after versioned ones.
 */
public final class MigrationFiles {
    private MigrationFiles() {
    }

    public static List<Path> collect(Path dir) throws IOException {
        List<Path> files = new ArrayList<>();
        // Directory symlinks are NOT followed, deliberately: Gradle's input fingerprint
        // (ConfigurableFileCollection.asFileTree) does not descend directory symlinks, so a
        // walker that did would analyze behind-symlink migrations the fingerprint never tracked —
        // an edit there would stay UP-TO-DATE and pass a stale gate. Not following keeps the
        // analyzed set and the fingerprinted set identical (and sidesteps symlink cycles). This
        // diverges from the Rust CLI, which follows via is_dir(); behind-symlink migrations are a
        // documented gap pending a joint symlink-policy decision.
        //
        // Dot-prefixed entries (.git, .backup/, .hidden.sql) are skipped, matching the Rust
        // walker and the Gradle fingerprint's dot excludes. The explicitly-passed root is exempt,
        // so a migration directory that is itself dot-prefixed still works.
        Files.walkFileTree(dir, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path subdir, BasicFileAttributes attrs) {
                return !subdir.equals(dir) && isDotEntry(subdir)
                        ? FileVisitResult.SKIP_SUBTREE
                        : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (!isDotEntry(file) && hasSqlExtension(fileName(file))) {
                    files.add(file);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        files.sort(MigrationFiles::compareFiles);
        return files;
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

    static int compareFiles(Path a, Path b) {
        int byParent = comparePaths(a.getParent(), b.getParent());
        if (byParent != 0) {
            return byParent;
        }
        return compareFileNames(fileName(a), fileName(b));
    }

    /** Component-wise byte comparison, mirroring Rust's {@code Path} ordering on Unix. */
    static int comparePaths(Path a, Path b) {
        if (a == null || b == null) {
            return a == null ? (b == null ? 0 : -1) : 1;
        }
        int countA = a.getNameCount();
        int countB = b.getNameCount();
        int shared = Math.min(countA, countB);
        for (int i = 0; i < shared; i++) {
            int c = compareUtf8(a.getName(i).toString(), b.getName(i).toString());
            if (c != 0) {
                return c;
            }
        }
        return Integer.compare(countA, countB);
    }

    /** Port of {@code version::compare}: (versioned rank, u64 segments, full name bytes). */
    public static int compareFileNames(String a, String b) {
        long[] segmentsA = parseVersion(a);
        long[] segmentsB = parseVersion(b);
        if ((segmentsA == null) != (segmentsB == null)) {
            return segmentsA != null ? -1 : 1;
        }
        if (segmentsA != null) {
            int shared = Math.min(segmentsA.length, segmentsB.length);
            for (int i = 0; i < shared; i++) {
                int c = Long.compareUnsigned(segmentsA[i], segmentsB[i]);
                if (c != 0) {
                    return c;
                }
            }
            int byLength = Integer.compare(segmentsA.length, segmentsB.length);
            if (byLength != 0) {
                return byLength;
            }
        }
        return compareUtf8(a, b);
    }

    /** Port of {@code version::parse_version}; returns {@code null} for unversioned names. */
    static long[] parseVersion(String name) {
        int i = 0;
        if (!name.isEmpty()) {
            char first = name.charAt(0);
            if (first == 'V' || first == 'v' || first == 'U' || first == 'u' || first == 'B' || first == 'b') {
                i = 1;
            }
        }
        List<Long> segments = new ArrayList<>();
        while (true) {
            int start = i;
            while (i < name.length() && isAsciiDigit(name.charAt(i))) {
                i++;
            }
            if (i == start) {
                return null;
            }
            try {
                segments.add(Long.parseUnsignedLong(name.substring(start, i)));
            } catch (NumberFormatException beyondU64) {
                return null;
            }
            if (i < name.length() && (name.charAt(i) == '_' || name.charAt(i) == '.')
                    && i + 1 < name.length() && isAsciiDigit(name.charAt(i + 1))) {
                i++;
            } else {
                break;
            }
        }
        long[] result = new long[segments.size()];
        for (int s = 0; s < result.length; s++) {
            result[s] = segments.get(s);
        }
        return result;
    }

    private static boolean isAsciiDigit(char c) {
        return c >= '0' && c <= '9';
    }

    static int compareUtf8(String a, String b) {
        byte[] bytesA = a.getBytes(StandardCharsets.UTF_8);
        byte[] bytesB = b.getBytes(StandardCharsets.UTF_8);
        int shared = Math.min(bytesA.length, bytesB.length);
        for (int i = 0; i < shared; i++) {
            int c = Integer.compare(bytesA[i] & 0xff, bytesB[i] & 0xff);
            if (c != 0) {
                return c;
            }
        }
        return Integer.compare(bytesA.length, bytesB.length);
    }

    private static String fileName(Path path) {
        Path name = path.getFileName();
        return name == null ? "" : name.toString();
    }
}
