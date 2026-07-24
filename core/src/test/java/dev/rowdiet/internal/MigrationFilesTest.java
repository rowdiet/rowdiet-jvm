package dev.rowdiet.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Ordering cases mirror rowdiet-core's version tests; collection mirrors fs.rs. */
class MigrationFilesTest {
    private static void assertOrder(String... names) {
        for (int i = 0; i + 1 < names.length; i++) {
            assertTrue(
                    MigrationFiles.compareFileNames(names[i], names[i + 1]) < 0,
                    names[i] + " should sort before " + names[i + 1]);
            assertTrue(
                    MigrationFiles.compareFileNames(names[i + 1], names[i]) > 0,
                    names[i + 1] + " should sort after " + names[i]);
        }
    }

    @Test
    void numericNotLexicographic() {
        assertOrder("V1__a.sql", "V2__b.sql", "V10__c.sql");
    }

    @Test
    void subVersionsSortBetween() {
        assertOrder("V1__a.sql", "V1_2__b.sql", "V2__c.sql");
        assertOrder("V1718984460__a.sql", "V1718984460_1__b.sql", "V1718984461__c.sql");
        assertOrder("V1.1__a.sql", "V1.2__b.sql");
    }

    @Test
    void unversionedAfterVersioned() {
        assertOrder("V9__a.sql", "R__seed_data.sql", "install.sql");
    }

    @Test
    void prefixLetters() {
        assertOrder("U1__undo.sql", "V2__x.sql");
        assertOrder("B1__baseline.sql", "V2__x.sql");
    }

    @Test
    void plainNumericPrefix() {
        assertOrder("20240101_init.sql", "20240201_more.sql");
    }

    @Test
    void versionlessPrefixIsUnversioned() {
        assertNull(MigrationFiles.parseVersion("Vx.sql"));
        assertNull(MigrationFiles.parseVersion("R__x.sql"));
    }

    @Test
    void beyondU64SegmentsAreUnversioned() {
        assertNull(MigrationFiles.parseVersion("V99999999999999999999__x.sql"));
        long[] maxU64 = MigrationFiles.parseVersion("V18446744073709551615__x.sql");
        assertEquals(1, maxU64.length);
        assertOrder("V1__a.sql", "V18446744073709551615__b.sql");
    }

    @Test
    void sqlExtensionMatchingIsCaseInsensitiveAndDotAware() {
        assertTrue(MigrationFiles.hasSqlExtension("a.sql"));
        assertTrue(MigrationFiles.hasSqlExtension("a.SQL"));
        assertTrue(MigrationFiles.hasSqlExtension("a.Sql"));
        assertTrue(MigrationFiles.hasSqlExtension("a.sQl"));
        assertTrue(MigrationFiles.hasSqlExtension("a.b.sql"));
        assertTrue(!MigrationFiles.hasSqlExtension(".sql"));
        assertTrue(!MigrationFiles.hasSqlExtension("a.sqlx"));
        assertTrue(!MigrationFiles.hasSqlExtension("sql"));
        assertTrue(!MigrationFiles.hasSqlExtension("a."));
    }

    @Test
    void extensionMatchingIsAsciiOnlyNotUnicodeCaseFolding() {
        // U+017F (ſ, long s) uppercases to 'S' under Unicode folding; the Rust side uses
        // eq_ignore_ascii_case, so this file must NOT be collected.
        assertTrue(!MigrationFiles.hasSqlExtension("a.ſql"));
    }

    @Test
    void collectDoesNotDescendDirectorySymlinks(@TempDir Path dir) throws IOException {
        // Consistency with Gradle's input fingerprint, which does not follow directory symlinks:
        // a behind-symlink migration must be invisible to BOTH, never analyzed-but-untracked.
        Path real = dir.resolve("real");
        Files.createDirectories(real);
        touch(real.resolve("V1__linked.sql"));
        Path scan = dir.resolve("scan");
        Files.createDirectories(scan);
        touch(scan.resolve("V0__base.sql"));
        try {
            Files.createSymbolicLink(scan.resolve("link"), real);
        } catch (java.io.IOException | UnsupportedOperationException noSymlinks) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "symlinks unavailable");
        }
        List<String> names = MigrationFiles.collect(scan).stream()
                .map(f -> scan.relativize(f).toString().replace(f.getFileSystem().getSeparator(), "/"))
                .collect(Collectors.toList());
        assertEquals(List.of("V0__base.sql"), names);
    }

    @Test
    void collectSkipsDotFilesAndDotDirectories(@TempDir Path dir) throws IOException {
        touch(dir.resolve("V1__a.sql"));
        touch(dir.resolve(".hidden.sql"));
        Files.createDirectories(dir.resolve(".backup"));
        touch(dir.resolve(".backup").resolve("V9__old.sql"));
        Files.createDirectories(dir.resolve("sub"));
        touch(dir.resolve("sub").resolve("V2__b.sql"));
        List<String> names = MigrationFiles.collect(dir).stream()
                .map(f -> dir.relativize(f).toString().replace(f.getFileSystem().getSeparator(), "/"))
                .collect(Collectors.toList());
        assertEquals(List.of("V1__a.sql", "sub/V2__b.sql"), names);
    }

    @Test
    void collectScansAnExplicitlyPassedDotRoot(@TempDir Path parent) throws IOException {
        Path dotRoot = parent.resolve(".migrations");
        Files.createDirectories(dotRoot);
        touch(dotRoot.resolve("V1__a.sql"));
        List<String> names = MigrationFiles.collect(dotRoot).stream()
                .map(f -> dotRoot.relativize(f).toString())
                .collect(Collectors.toList());
        assertEquals(List.of("V1__a.sql"), names);
    }

    @Test
    void collectIncludesAndReadsThroughSymlinkedSqlFiles(@TempDir Path dir) throws IOException {
        // The no-follow gap is directories only: a *.sql that is itself a symlink to a real file
        // is still collected (walkFileTree visits the link) and read through (readAllBytes follows
        // it). Parity target for the Rust side: dir-skip on file_type, read-through on files.
        Path scan = Files.createDirectories(dir.resolve("scan"));
        Path target = dir.resolve("target.sql");
        Files.write(target, "CREATE TABLE linked (id bigint NOT NULL);".getBytes());
        touch(scan.resolve("V1__real.sql"));
        try {
            Files.createSymbolicLink(scan.resolve("V2__link.sql"), target);
        } catch (java.io.IOException | UnsupportedOperationException noSymlinks) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "symlinks unavailable");
        }
        List<Path> files = MigrationFiles.collect(scan);
        List<String> names = files.stream()
                .map(f -> f.getFileName().toString())
                .collect(Collectors.toList());
        assertEquals(List.of("V1__real.sql", "V2__link.sql"), names);
        Path link = files.stream().filter(f -> f.getFileName().toString().equals("V2__link.sql"))
                .findFirst().orElseThrow();
        assertEquals("CREATE TABLE linked (id bigint NOT NULL);",
                new String(Files.readAllBytes(link), java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    void collectDoesNotLoopOnASymlinkCycle(@TempDir Path dir) throws IOException {
        // Not following symlinks also means a cycle can't be traversed — no FileSystemLoopException,
        // no repeated collection. (Following would throw; core, following via is_dir(), spins.)
        Path sub = dir.resolve("sub");
        Files.createDirectories(sub);
        touch(sub.resolve("V1__x.sql"));
        try {
            Files.createSymbolicLink(sub.resolve("loop"), dir);
        } catch (java.io.IOException | UnsupportedOperationException noSymlinks) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "symlinks unavailable");
        }
        List<String> names = MigrationFiles.collect(dir).stream()
                .map(f -> dir.relativize(f).toString().replace(f.getFileSystem().getSeparator(), "/"))
                .collect(Collectors.toList());
        assertEquals(List.of("sub/V1__x.sql"), names);
    }

    @Test
    void collectGroupsByDirectoryThenVersionSorts(@TempDir Path dir) throws IOException {
        Files.createDirectories(dir.resolve("sub"));
        touch(dir.resolve("V10__b.sql"));
        touch(dir.resolve("V2__a.sql"));
        touch(dir.resolve("R__seed.sql"));
        touch(dir.resolve("upper.SQL"));
        touch(dir.resolve("notes.txt"));
        touch(dir.resolve("sub").resolve("V1__c.sql"));
        List<String> names = MigrationFiles.collect(dir).stream()
                .map(f -> dir.relativize(f).toString().replace(f.getFileSystem().getSeparator(), "/"))
                .collect(Collectors.toList());
        assertEquals(List.of("V2__a.sql", "V10__b.sql", "R__seed.sql", "upper.SQL", "sub/V1__c.sql"), names);
    }

    private static void touch(Path file) throws IOException {
        Files.write(file, new byte[0]);
    }
}
