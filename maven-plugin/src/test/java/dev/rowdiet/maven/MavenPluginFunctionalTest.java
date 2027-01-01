package dev.rowdiet.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Real mvn invocations against fixture poms resolving the plugin from the build-local repo. */
class MavenPluginFunctionalTest {
    private static final String VERSION = System.getProperty("rowdiet.version");
    private static final String REPO = System.getProperty("rowdiet.repository");

    @TempDir
    static Path sharedLocalRepo;

    @TempDir
    Path projectDir;

    private static final String OPTIMAL_SQL =
            "CREATE TABLE optimal (id bigint, created_at timestamptz, enabled boolean);\n";
    private static final String WASTEFUL_SQL =
            "CREATE TABLE account (enabled boolean, id bigint, priority boolean, created_at timestamptz);\n";
    private static final String FIXED_SQL =
            "CREATE TABLE account (enabled boolean, priority boolean, id bigint, created_at timestamptz);\n";

    static final class Result {
        final int exitCode;
        final String output;

        Result(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output;
        }
    }

    @BeforeAll
    static void requireMaven() throws IOException, InterruptedException {
        boolean available;
        try {
            Process probe = new ProcessBuilder("mvn", "-v").redirectErrorStream(true).start();
            probe.getInputStream().readAllBytes();
            available = probe.waitFor(60, TimeUnit.SECONDS) && probe.exitValue() == 0;
        } catch (IOException notOnPath) {
            available = false;
        }
        Assumptions.assumeTrue(available, "mvn not available on PATH");
    }

    private void writeFixture(String pluginConfiguration) throws IOException {
        writeFixture(pluginConfiguration, "");
    }

    private void writeFixture(String pluginConfiguration, String modules) throws IOException {
        String pom = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<project xmlns=\"http://maven.apache.org/POM/4.0.0\""
                + " xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\""
                + " xsi:schemaLocation=\"http://maven.apache.org/POM/4.0.0"
                + " http://maven.apache.org/xsd/maven-4.0.0.xsd\">\n"
                + "  <modelVersion>4.0.0</modelVersion>\n"
                + "  <groupId>fixture</groupId>\n"
                + "  <artifactId>fixture</artifactId>\n"
                + "  <version>0</version>\n"
                + "  <packaging>pom</packaging>\n"
                + modules
                + "  <repositories><repository><id>rowdiet-local</id><url>" + repoUrl()
                + "</url></repository></repositories>\n"
                + "  <pluginRepositories><pluginRepository><id>rowdiet-local</id><url>" + repoUrl()
                + "</url></pluginRepository></pluginRepositories>\n"
                + "  <build><plugins><plugin>\n"
                + "    <groupId>dev.rowdiet</groupId>\n"
                + "    <artifactId>rowdiet-maven-plugin</artifactId>\n"
                + "    <version>" + VERSION + "</version>\n"
                + pluginConfiguration
                + "    <executions><execution><goals><goal>check</goal></goals></execution></executions>\n"
                + "  </plugin></plugins></build>\n"
                + "</project>\n";
        Files.write(projectDir.resolve("pom.xml"), pom.getBytes(StandardCharsets.UTF_8));
        // Maven 4 warns when no folder shows where the project begins.
        Files.createDirectories(projectDir.resolve(".mvn"));
    }

    private static String repoUrl() {
        return new File(REPO).toURI().toString();
    }

    private void writeModule(String name) throws IOException {
        writeModule(name, "fixture", "");
    }

    private void writeModule(String folder, String parent, String modules) throws IOException {
        write(folder + "/pom.xml", "<project xmlns=\"http://maven.apache.org/POM/4.0.0\">\n"
                + "  <modelVersion>4.0.0</modelVersion>\n"
                + "  <parent><groupId>fixture</groupId><artifactId>" + parent
                + "</artifactId><version>0</version></parent>\n"
                + "  <artifactId>" + Path.of(folder).getFileName() + "</artifactId>\n"
                + "  <packaging>pom</packaging>\n"
                + modules
                + "</project>\n");
    }

    private void writeMigration(String name, String sql) throws IOException {
        write("src/main/resources/db/migration/" + name, sql);
    }

    private void write(String path, String content) throws IOException {
        Path file = projectDir.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private Result mvn(String... goals) throws IOException, InterruptedException {
        return mvn(Map.of("GITHUB_ACTIONS", "false"), goals);
    }

    private Result mvn(Map<String, String> environment, String... goals) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("mvn");
        command.add("-B");
        command.add("-ntp");
        command.add("-Dmaven.repo.local=" + sharedLocalRepo);
        command.addAll(List.of(goals));
        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(projectDir.toFile())
                .redirectErrorStream(true);
        builder.environment().putAll(environment);
        builder.environment().putIfAbsent("JAVA_HOME", System.getProperty("java.home"));
        Process process = builder.start();
        byte[] output = process.getInputStream().readAllBytes();
        assertTrue(process.waitFor(10, TimeUnit.MINUTES), "mvn timed out");
        return new Result(process.exitValue(), new String(output, StandardCharsets.UTF_8));
    }

    @Test
    void passesOnACleanMigration() throws Exception {
        writeFixture("");
        writeMigration("V1__init.sql", OPTIMAL_SQL);
        Result result = mvn("verify");
        assertEquals(0, result.exitCode, result.output);
        assertTrue(result.output.contains("[INFO] ok: 1 new table in 1 migration"), result.output);
    }

    @Test
    void failsWithTheReport() throws Exception {
        writeFixture("");
        writeMigration("V1__init.sql", WASTEFUL_SQL);
        Result result = mvn("verify");
        assertNotEquals(0, result.exitCode, result.output);
        String path = "src/main/resources/db/migration/V1__init.sql";
        assertTrue(
                result.output.contains("[ERROR] " + path + ":1: account wastes about 8 bytes per row\n"
                        + "    fix: move priority above id\n\n"),
                result.output);
        assertTrue(
                result.output.contains(
                        "\nIf these migrations have run in production already, leave them out: <after>1</after>\n"),
                result.output);
        assertFalse(result.output.contains("::error"), result.output);
        writeMigration("V2__more.sql", WASTEFUL_SQL.replace("account", "größe"));
        // With a log file Maven 3 redirects System.out, too. Maven 4 always does.
        Result inActions = mvn(
                Map.of("GITHUB_ACTIONS", "true", "GITHUB_WORKSPACE", projectDir.toString()),
                "verify", "-l", "build.log");
        assertTrue(inActions.output.startsWith("::error file=" + path + ",line=1,title=rowdiet::"), inActions.output);
        String more = path.replace("V1__init", "V2__more");
        assertTrue(
                inActions.output.contains(
                        "\n::error file=" + more + ",line=1,title=rowdiet::" + more + ":1: größe wastes about"),
                inActions.output);
    }

    @Test
    void onlyTheDefaultDirectoryMayBeMissing() throws Exception {
        writeFixture("");
        Result result = mvn("verify");
        assertEquals(0, result.exitCode, result.output);
        assertTrue(result.output.contains("[INFO] rowdiet: nothing to check, there are no .sql files in "),
                result.output);
        Files.createDirectories(projectDir.resolve("src/main/resources/db/migration"));
        assertEquals(0, mvn("verify").exitCode);
        writeFixture("    <configuration><migrationDirs><dir>db/migratoin</dir></migrationDirs></configuration>\n");
        Result configured = mvn("verify");
        assertNotEquals(0, configured.exitCode, configured.output);
        assertTrue(configured.output.contains("not a directory: "), configured.output);
    }

    @Test
    void afterLeavesOutWhatHasRun() throws Exception {
        writeFixture("    <configuration><after>1</after></configuration>\n");
        writeMigration("V1__init.sql", WASTEFUL_SQL);
        Result result = mvn("verify");
        assertEquals(0, result.exitCode, result.output);
        assertTrue(result.output.contains("[INFO] ok: no migrations after 1"), result.output);
    }

    @Test
    void theCommandLineSkipsTheCheckOrStartsItLater() throws Exception {
        writeFixture("");
        writeMigration("V1__init.sql", WASTEFUL_SQL);
        Path report = projectDir.resolve("target/rowdiet/rowdiet.json");
        Result skipped = mvn("verify", "-Drowdiet.skip=true");
        assertEquals(0, skipped.exitCode, skipped.output);
        assertFalse(Files.exists(report));
        Result later = mvn("verify", "-Drowdiet.after=1");
        assertEquals(0, later.exitCode, later.output);
        assertTrue(Files.exists(report));
        Result tooLate = mvn("verify", "-Drowdiet.after=2");
        assertNotEquals(0, tooLate.exitCode, tooLate.output);
        assertTrue(tooLate.output.contains("nothing to check after 2, the newest migration is 1"), tooLate.output);
        assertFalse(Files.exists(report));
    }

    @Test
    void modulesInheritTheSettingsOfTheirParent() throws Exception {
        writeFixture("    <configuration>\n"
                + "      <migrationDirs><dir>db/changes</dir></migrationDirs>\n"
                + "      <assumeTypes><embedding>fixed:16:d</embedding></assumeTypes>\n"
                + "    </configuration>\n",
                "  <modules><module>app</module><module>ledger</module></modules>\n");
        writeModule("app");
        writeModule("ledger");
        write("db/changes/V1__init.sql", OPTIMAL_SQL);
        write("app/db/changes/V1__init.sql", "CREATE TABLE t (a boolean, v embedding, b boolean, w embedding);\n");
        write("ledger/db/changes/V3__broken.sql", "CREATE TABLE broken (id bigint,;\n");
        String checkout = projectDir.getParent().toString();
        Result result = mvn(Map.of("GITHUB_ACTIONS", "false", "GITHUB_WORKSPACE", checkout), "verify", "-fae");
        assertNotEquals(0, result.exitCode, result.output);
        assertTrue(result.output.contains("[ERROR] app/db/changes/V1__init.sql:1: t wastes about"), result.output);
        assertTrue(result.output.contains("\n    fix: move b above v\n"), result.output);
        assertTrue(result.output.contains(
                "[WARNING] ledger/db/changes/V3__broken.sql:1: warning: table broken is not checked"), result.output);
        assertTrue(result.output.contains("leave them out: <after>3</after>\n"), result.output);
        String app = projectDir.getFileName() + "/app/db/changes/V1__init.sql";
        Result annotated = mvn(Map.of("GITHUB_ACTIONS", "true", "GITHUB_WORKSPACE", checkout), "verify", "-fae");
        assertTrue(annotated.output.contains("\n::error file=" + app + ",line=1,title=rowdiet::"), annotated.output);
    }

    @Test
    void eachModuleHasItsOwnDefaultDirectory() throws Exception {
        writeFixture("", "  <modules><module>app</module></modules>\n");
        writeModule("app");
        write("app/src/main/resources/db/migration/V1__init.sql", WASTEFUL_SQL);
        Result result = mvn("verify");
        assertNotEquals(0, result.exitCode, result.output);
        String path = "app/src/main/resources/db/migration/V1__init.sql";
        assertTrue(result.output.contains("[ERROR] " + path + ":1: account wastes about"), result.output);
    }

    /** With its reduced POM in target, shade makes target the project.basedir. */
    @Test
    void shadeDoesNotHideTheMigrations() throws Exception {
        String plugin = "<plugin><artifactId>maven-%s-plugin</artifactId><version>%s</version><configuration>%s"
                + "</configuration><executions><execution><phase>package</phase><goals><goal>%1$s</goal></goals>"
                + "</execution></executions></plugin>";
        String reducedPom = "<dependencyReducedPomLocation>target/reduced.xml</dependencyReducedPomLocation>";
        // Without a dependency there is nothing to reduce.
        writeFixture("", "  <dependencies><dependency><groupId>javax.inject</groupId>"
                + "<artifactId>javax.inject</artifactId><version>1</version></dependency></dependencies>\n"
                + "  <profiles><profile><id>shade</id><build><plugins>" + String.format(plugin, "jar", "3.4.1", "")
                + String.format(plugin, "shade", "3.6.0", reducedPom) + "</plugins></build></profile></profiles>\n");
        writeMigration("V1__init.sql", WASTEFUL_SQL);
        Result result = mvn("verify", "-Pshade");
        assertNotEquals(0, result.exitCode, result.output);
        String path = "src/main/resources/db/migration/V1__init.sql";
        assertTrue(result.output.contains("[ERROR] " + path + ":1: account wastes about"), result.output);
    }

    @Test
    void anotherExecutionChecksAnotherSequence() throws Exception {
        writeFixture("    <configuration><after>1</after></configuration>\n");
        Path pom = projectDir.resolve("pom.xml");
        Files.writeString(pom, Files.readString(pom).replace("<executions>", "<executions><execution>"
                + "<id>ledger</id><goals><goal>check</goal></goals><configuration>"
                + "<migrationDirs><dir>db/ledger</dir></migrationDirs><after>7</after>"
                + "<reportFile>${project.build.directory}/rowdiet/ledger.json</reportFile>"
                + "</configuration></execution>"));
        writeMigration("V1__init.sql", WASTEFUL_SQL);
        write("db/ledger/V8__init.sql", OPTIMAL_SQL);
        Result result = mvn("verify");
        assertEquals(0, result.exitCode, result.output);
        assertTrue(result.output.contains("[INFO] ok: no migrations after 1"), result.output);
        assertTrue(result.output.contains("[INFO] ok: 1 new table in 1 migration after 7"), result.output);
        for (String report : List.of("rowdiet", "ledger")) {
            assertTrue(Files.exists(projectDir.resolve("target/rowdiet/" + report + ".json")), report);
        }
    }

    /** The report of a check names this command, and it works as it stands. */
    private Result follow(String check, String command) throws Exception {
        Result failed = mvn(check.split(" "));
        assertTrue(failed.output.contains(", let rowdiet make the edits: mvn " + command + "\n"), failed.output);
        Result fixed = mvn(command.split(" "));
        assertEquals(0, fixed.exitCode, fixed.output);
        return fixed;
    }

    /** The first migration of each module. */
    private List<String> first(String... modules) throws IOException {
        List<String> migrations = new ArrayList<>();
        for (String module : modules) {
            Path folder = projectDir.resolve(module).resolve("src/main/resources/db/migration");
            migrations.add(Files.readString(folder.resolve("V1__init.sql")));
        }
        return migrations;
    }

    @Test
    void theCommandInTheReportMakesTheEdits() throws Exception {
        writeFixture("", "  <modules><module>app</module><module>ledger</module></modules>\n");
        for (String module : List.of("app", "ledger")) {
            writeModule(module);
            write(module + "/src/main/resources/db/migration/V0__fine.sql", OPTIMAL_SQL);
            write(module + "/src/main/resources/db/migration/V1__init.sql", WASTEFUL_SQL);
        }
        // No shell runs it without the executable bit.
        write("mvnw", "");
        Result refused = mvn("-pl", "app,ledger", "rowdiet:check@default", "-Drowdiet.fixAfter=0");
        assertNotEquals(0, refused.exitCode, refused.output);
        assertTrue(refused.output.contains("rowdiet: each check has its own versions, so name one for the edits "
                + "and run it alone, for example: mvn -f app rowdiet:check@default -Drowdiet.fixAfter=VERSION"),
                refused.output);
        assertEquals(List.of(WASTEFUL_SQL, WASTEFUL_SQL), first("app", "ledger"));
        Result fixed = follow("-pl ledger verify", "-f ledger rowdiet:check@default -Drowdiet.fixAfter=0");
        assertTrue(fixed.output.contains("[INFO] fixed src/main/resources/db/migration/V1__init.sql:1: "
                + "move priority above id\n[INFO] Code in other places"), fixed.output);
        assertTrue(fixed.output.contains("[INFO] ok: 2 new tables in 2 migrations\n"), fixed.output);
        // Maven 3.9 and later check how the parameters are set.
        assertFalse(fixed.output.contains("[WARNING]"), fixed.output);
        assertEquals(List.of(WASTEFUL_SQL, FIXED_SQL), first("app", "ledger"));
    }

    @Test
    void aModuleWithModulesCanHaveMigrationsToo() throws Exception {
        writeFixture("", "  <modules><module>services</module></modules>\n");
        writeModule("services", "fixture", "  <modules><module>app</module></modules>\n");
        writeModule("services/app", "services", "");
        for (String module : List.of("", "services/", "services/app/")) {
            write(module + "src/main/resources/db/migration/V1__init.sql", WASTEFUL_SQL);
        }
        // The user stands above it.
        write("services/mvnw", "");
        assertTrue(projectDir.resolve("services/mvnw").toFile().setExecutable(true));
        String goal = "rowdiet:check@default -Drowdiet.fixAfter=none";
        follow("verify", "-N " + goal);
        assertEquals(List.of(FIXED_SQL, WASTEFUL_SQL, WASTEFUL_SQL), first("", "services", "services/app"));
        follow("-f services verify", "-f services -N " + goal);
        assertEquals(List.of(FIXED_SQL, FIXED_SQL, WASTEFUL_SQL), first("", "services", "services/app"));
        follow("verify", "-f services/app " + goal);
        assertEquals(List.of(FIXED_SQL, FIXED_SQL, FIXED_SQL), first("", "services", "services/app"));
    }

    /** Without them the same command could edit the migrations of another database. */
    @Test
    void theCommandHasTheProfilesAndThePomOfTheRun() throws Exception {
        String byItself = "<profile><id>java</id><activation><jdk>[11,)</jdk></activation></profile></profiles>";
        writeFixture("    <configuration><migrationDirs><dir>${db}</dir></migrationDirs></configuration>\n",
                "  <properties><db>shop</db></properties>\n  <modules><module>app</module><module>bank-pom.xml</module>"
                        + "</modules>\n" + profile("ledger", "<db>ledger</db>").replace("</profiles>", byItself));
        writeModule("app");
        writeModule("bank", "fixture", profile("bank", "<db>bank</db>"));
        write("bank-pom.xml", Files.readString(projectDir.resolve("bank/pom.xml"))
                .replace("</parent>", "<relativePath>pom.xml</relativePath></parent>"));
        for (String folder : List.of("shop", "ledger", "bank", "app/shop", "app/ledger")) {
            write(folder + "/V1__init.sql", WASTEFUL_SQL);
        }
        write("settings.xml", "<settings><activeProfiles><activeProfile>company</activeProfile></activeProfiles>"
                + profile("company", "") + "</settings>\n");
        String goal = " rowdiet:check@default -Drowdiet.fixAfter=none";
        String check = "-s settings.xml -Pledger,bank -fn verify";
        follow(check, "-Pledger -N" + goal);
        follow(check, "-f app -Pledger" + goal);
        follow(check, "-f bank-pom.xml -Pledger,bank" + goal);
        for (String fixed : List.of("ledger", "app/ledger", "bank")) {
            assertEquals(FIXED_SQL, Files.readString(projectDir.resolve(fixed + "/V1__init.sql")));
        }
        for (String other : List.of("shop", "app/shop")) {
            assertEquals(WASTEFUL_SQL, Files.readString(projectDir.resolve(other + "/V1__init.sql")));
        }
    }

    /** Polyglot Maven reads pom.yaml, and builds with a POM of its own that is gone after the build. */
    @Test
    void theCommandHasThePomOfTheUser() throws Exception {
        writeFixture("");
        write("app/src/main/resources/db/migration/V1__init.sql", WASTEFUL_SQL);
        for (String pom : List.of("pom.yaml", ".polyglot.pom.yaml")) {
            Files.copy(projectDir.resolve("pom.xml"), projectDir.resolve("app").resolve(pom));
        }
        follow("-f app/.polyglot.pom.yaml verify", "-f app/pom.yaml rowdiet:check@default -Drowdiet.fixAfter=none");
    }

    private static String profile(String id, String properties) {
        return "  <profiles><profile><id>" + id + "</id><properties>" + properties
                + "</properties></profile></profiles>\n";
    }

    /** A module can have several executions, and a phase runs them all. */
    @Test
    void aPhaseMakesNoEdits() throws Exception {
        writeFixture("", "  <modules><module>app</module></modules>\n");
        writeModule("app");
        write("app/src/main/resources/db/migration/V1__init.sql", WASTEFUL_SQL);
        write("mvnw", "");
        assertTrue(projectDir.resolve("mvnw").toFile().setExecutable(true));
        Result refused = mvn("-pl", "app", "verify", "-Drowdiet.fixAfter=none");
        assertNotEquals(0, refused.exitCode, refused.output);
        assertTrue(refused.output.contains(
                "for example: ./mvnw -f app rowdiet:check@default -Drowdiet.fixAfter=VERSION"), refused.output);
        assertEquals(List.of(WASTEFUL_SQL), first("app"));
    }

    @Test
    void theCheckAfterTheEditsIsLikeAnyOther() throws Exception {
        writeFixture("    <configuration><assumeTypes><embedding>fixed:16:d</embedding></assumeTypes>"
                + "</configuration>\n");
        String byPosition = WASTEFUL_SQL + "INSERT INTO account VALUES (true, 1, true, now());\n";
        writeMigration("V1__init.sql", byPosition);
        writeMigration("V2__more.sql", "CREATE TABLE t (a boolean, v embedding, b boolean, w embedding);\n");
        Result left = mvn(Map.of("GITHUB_ACTIONS", "true"), "rowdiet:check@default", "-Drowdiet.fixAfter=none");
        assertNotEquals(0, left.exitCode, left.output);
        String folder = "src/main/resources/db/migration/";
        assertTrue(left.output.contains("[INFO] fixed " + folder + "V2__more.sql:1: "), left.output);
        assertTrue(left.output.contains("[ERROR] " + folder + "V1__init.sql:1: account wastes"), left.output);
        assertTrue(left.output.contains("\nWhat is left needs an edit by hand: "), left.output);
        assertTrue(left.output.contains("::error file=" + folder + "V1__init.sql,line=1,"), left.output);
        String report = Files.readString(projectDir.resolve("target/rowdiet/rowdiet.json"));
        assertTrue(report.contains("\"findings\":[{"), report);
        assertEquals(byPosition, Files.readString(projectDir.resolve(folder + "V1__init.sql")));
        assertEquals("CREATE TABLE t (a boolean, b boolean, v embedding, w embedding);\n",
                Files.readString(projectDir.resolve(folder + "V2__more.sql")));
    }

    @Test
    void theEditsOfAnExecutionHaveItsSettings() throws Exception {
        writeFixture("    <configuration><after>1</after></configuration>\n");
        Path pom = projectDir.resolve("pom.xml");
        Files.writeString(pom, Files.readString(pom).replace("<executions>", "<executions><execution>"
                + "<id>ledger</id><goals><goal>check</goal></goals><configuration>"
                + "<migrationDirs><dir>db/ledger</dir></migrationDirs><after>7</after></configuration></execution>"));
        writeMigration("V1__init.sql", WASTEFUL_SQL);
        write("db/ledger/V7__init.sql", WASTEFUL_SQL);
        write("db/ledger/V8__more.sql", WASTEFUL_SQL);
        Result tooEarly = mvn("rowdiet:check@ledger", "-Drowdiet.fixAfter=none");
        assertNotEquals(0, tooEarly.exitCode, tooEarly.output);
        assertTrue(tooEarly.output.contains("`after` says that the migrations up to 7 have run"), tooEarly.output);
        follow("verify", "rowdiet:check@ledger -Drowdiet.fixAfter=7");
        assertEquals(WASTEFUL_SQL, Files.readString(projectDir.resolve("db/ledger/V7__init.sql")));
        assertEquals(FIXED_SQL, Files.readString(projectDir.resolve("db/ledger/V8__more.sql")));
        assertEquals(List.of(WASTEFUL_SQL), first(""));
    }
}
