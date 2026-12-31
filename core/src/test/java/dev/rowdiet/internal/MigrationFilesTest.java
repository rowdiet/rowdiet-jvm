package dev.rowdiet.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rowdiet.RowdietException;
import dev.rowdiet.SqlSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MigrationFilesTest {
    /** The names of the files below {@code dir}, which start there. */
    private static List<String> collected(Path dir) {
        return read(dir, dir);
    }

    private static List<String> read(Path root, Path... dirs) {
        return read(root, null, dirs);
    }

    private static List<String> read(Path root, String githubWorkspace, Path... dirs) {
        return MigrationFiles.read(List.of(dirs), root, githubWorkspace).stream()
                .map(SqlSource::name)
                .collect(Collectors.toList());
    }

    private static void touch(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, new byte[0]);
    }

    private static void link(Path link, Path target) {
        try {
            Files.createDirectories(link.getParent());
            Files.createSymbolicLink(link, target);
        } catch (IOException | UnsupportedOperationException noSymlinks) {
            Assumptions.assumeTrue(false, "symlinks unavailable");
        }
    }

    @Test
    void findsTheSqlFilesBelowAFolder(@TempDir Path dir) throws IOException {
        touch(dir.resolve("V1__a.sql"));
        touch(dir.resolve("upper.SQL"));
        touch(dir.resolve("notes.txt"));
        touch(dir.resolve("sub/deeper/V2__b.sql"));
        assertEquals(List.of("V1__a.sql", "sub/deeper/V2__b.sql", "upper.SQL"), collected(dir));
        assertTrue(MigrationFiles.areIn(dir));
        assertFalse(MigrationFiles.areIn(Files.createDirectories(dir.resolve("empty"))));
        assertFalse(MigrationFiles.areIn(dir.resolve("missing")));
    }

    @Test
    void readsFolderByFolder(@TempDir Path dir) throws IOException {
        touch(dir.resolve("a.sql"));
        touch(dir.resolve("a/b.sql"));
        assertEquals(List.of("a/b.sql", "a.sql"), collected(dir));
    }

    @Test
    void namesStartAtTheRoot(@TempDir Path root, @TempDir Path elsewhere) throws IOException {
        touch(root.resolve("app/db/V1.sql"));
        touch(elsewhere.resolve("V2.sql"));
        String outside = elsewhere.resolve("V2.sql").toString().replace('\\', '/');
        assertEquals(List.of("app/db/V1.sql", outside), read(root, root.resolve("app/db"), elsewhere));
    }

    @Test
    void namesStartAtTheCheckoutInGithubActions(@TempDir Path checkout, @TempDir Path elsewhere) throws IOException {
        Path project = checkout.resolve("services/app");
        touch(project.resolve("db/V1.sql"));
        assertEquals(List.of("services/app/db/V1.sql"), read(project, checkout.toString(), project.resolve("db")));
        assertEquals(List.of("db/V1.sql"), read(project, elsewhere.toString(), project.resolve("db")));
        assertEquals(List.of("db/V1.sql"), read(project, "", project.resolve("db")));
    }

    @Test
    void foldersThatOverlapCountOnce(@TempDir Path dir) throws IOException {
        touch(dir.resolve("V1.sql"));
        touch(dir.resolve("extra/V2.sql"));
        assertEquals(List.of("V1.sql", "extra/V2.sql"), read(dir, dir, dir.resolve("extra"), dir));
    }

    @Test
    void theErrorSaysWhyAFileCannotBeRead(@TempDir Path dir) throws IOException {
        touch(dir.resolve("V1.sql"));
        link(dir.resolve("V2.sql"), dir.resolve("gone.sql"));
        RowdietException error = assertThrows(RowdietException.class, () -> collected(dir));
        assertTrue(error.getMessage().contains("V2.sql: java.nio.file.NoSuchFileException"), error.getMessage());
    }

    @Test
    void skipsEntriesWithADotUnlessTheyAreTheFolderItself(@TempDir Path dir) throws IOException {
        Path root = dir.resolve(".migrations");
        touch(root.resolve("V1__a.sql"));
        touch(root.resolve(".hidden.sql"));
        touch(root.resolve(".backup/V9__old.sql"));
        assertEquals(List.of("V1__a.sql"), collected(root));
    }

    @Test
    void followsLinksToFilesButNotToFolders(@TempDir Path dir) throws IOException {
        Path root = dir.resolve("migrations");
        touch(dir.resolve("elsewhere/V1__linked.sql"));
        link(root.resolve("folder"), dir.resolve("elsewhere"));
        link(root.resolve("loop"), root);
        link(root.resolve("V2__file.sql"), dir.resolve("elsewhere/V1__linked.sql"));
        assertEquals(List.of("V2__file.sql"), collected(root));
    }

    @Test
    void theFolderItselfCanBeALink(@TempDir Path dir) throws IOException {
        touch(dir.resolve("shared/V1.sql"));
        link(dir.resolve("app/migrations"), dir.resolve("shared"));
        assertEquals(List.of("shared/V1.sql"), read(dir, dir.resolve("app/migrations")));
    }

    @Test
    void theExtensionIsSqlInEitherCase() {
        for (String name : List.of("a.sql", "a.SQL", "a.sQl", "a.b.sql")) {
            assertTrue(MigrationFiles.hasSqlExtension(name), name);
        }
        // The upper case of U+017F is S.
        for (String name : List.of(".sql", "a.sqlx", "sql", "a.", "a.\u017fql")) {
            assertFalse(MigrationFiles.hasSqlExtension(name), name);
        }
    }
}
