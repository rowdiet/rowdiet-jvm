package dev.rowdiet.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Real mvn invocations against fixture poms resolving the plugin from the build-local repo. */
class MavenPluginFunctionalTest {
    private static final String VERSION = System.getProperty("rowdiet.version");
    private static final String REPO = System.getProperty("rowdiet.functionalRepo");
    private static final String PLUGIN_GAV = "dev.rowdiet:rowdiet-maven-plugin:" + VERSION;
    private static Path sharedLocalRepo;

    @TempDir
    Path projectDir;

    private static final String OPTIMAL_SQL = "CREATE TABLE optimal_layout (id bigint NOT NULL,"
            + " created_at timestamptz NOT NULL, enabled boolean NOT NULL);\n";
    private static final String WASTEFUL_SQL = "CREATE TABLE wasteful_layout (enabled boolean,"
            + " id bigint NOT NULL, priority boolean, created_at timestamptz);\n";
    private static final String EXCLUDE_SQL = "CREATE TABLE booking (room int NOT NULL,"
            + " during tsrange NOT NULL, EXCLUDE USING gist (room WITH =, during WITH &&));\n";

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
        sharedLocalRepo = Files.createTempDirectory("rowdiet-mvn-repo");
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

    private void writeFixture(String pluginConfiguration, String pluginDependencies) throws IOException {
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
                + "  <repositories><repository><id>rowdiet-local</id><url>" + repoUrl()
                + "</url></repository></repositories>\n"
                + "  <pluginRepositories><pluginRepository><id>rowdiet-local</id><url>" + repoUrl()
                + "</url></pluginRepository></pluginRepositories>\n"
                + "  <build><plugins><plugin>\n"
                + "    <groupId>dev.rowdiet</groupId>\n"
                + "    <artifactId>rowdiet-maven-plugin</artifactId>\n"
                + "    <version>" + VERSION + "</version>\n"
                + pluginConfiguration
                + pluginDependencies
                + "    <executions><execution><goals><goal>check</goal></goals></execution></executions>\n"
                + "  </plugin></plugins></build>\n"
                + "</project>\n";
        Files.write(projectDir.resolve("pom.xml"), pom.getBytes(StandardCharsets.UTF_8));
    }

    private static String repoUrl() {
        return new File(REPO).toURI().toString();
    }

    private void writeMigration(String name, String sql) throws IOException {
        Path dir = projectDir.resolve("src/main/resources/db/migration");
        Files.createDirectories(dir);
        Files.write(dir.resolve(name), sql.getBytes(StandardCharsets.UTF_8));
    }

    private Result mvn(String... goals) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("mvn");
        command.add("-B");
        command.add("-ntp");
        command.add("-Dmaven.repo.local=" + sharedLocalRepo);
        command.addAll(List.of(goals));
        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(projectDir.toFile())
                .redirectErrorStream(true);
        builder.environment().remove("GITHUB_STEP_SUMMARY");
        builder.environment().put("GITHUB_ACTIONS", "false");
        builder.environment().putIfAbsent("JAVA_HOME", System.getProperty("java.home"));
        Process process = builder.start();
        byte[] output = process.getInputStream().readAllBytes();
        assertTrue(process.waitFor(10, TimeUnit.MINUTES), "mvn timed out");
        return new Result(process.exitValue(), new String(output, StandardCharsets.UTF_8));
    }

    @Test
    void passesOnOptimalMigrations() throws Exception {
        writeFixture("", "");
        writeMigration("V1__init.sql", OPTIMAL_SQL);
        Result result = mvn("verify");
        assertEquals(0, result.exitCode, result.output);
        assertTrue(result.output.contains("rowdiet: 1 table(s) analyzed, 0 with avoidable waste (gate 0 B/row)"),
                result.output);
    }

    @Test
    void failsOnWastefulMigrationsWithReadableReport() throws Exception {
        writeFixture("", "");
        writeMigration("V1__init.sql", WASTEFUL_SQL);
        Result result = mvn("verify");
        assertNotEquals(0, result.exitCode, result.output);
        assertTrue(result.output.contains("wasteful_layout"), result.output);
        assertTrue(result.output.contains("rowdiet: 1 table(s) over the fail-over gate"), result.output);
    }

    @Test
    void baselineFreezesDebtAndGatesNewViolations() throws Exception {
        writeFixture("", "");
        writeMigration("V1__init.sql", WASTEFUL_SQL);
        Result generate = mvn(PLUGIN_GAV + ":baseline");
        assertEquals(0, generate.exitCode, generate.output);
        String baseline = Files.readString(projectDir.resolve("rowdiet-baseline.json"));
        assertTrue(baseline.contains("\"wasteful_layout\""), baseline);
        assertTrue(baseline.contains("\"layout\": \"f1c,f8d,f1c,f8d\""), baseline);
        Result frozen = mvn("verify");
        assertEquals(0, frozen.exitCode, frozen.output);
        assertTrue(frozen.output.contains("1 baselined"), frozen.output);
        writeMigration("V2__more.sql", "CREATE TABLE fresh_offender (flag boolean, id bigint NOT NULL,"
                + " extra boolean, created_at timestamptz);\n");
        Result regressed = mvn("verify");
        assertNotEquals(0, regressed.exitCode, regressed.output);
        assertTrue(regressed.output.contains("fresh_offender"), regressed.output);
        Result accepted = mvn(PLUGIN_GAV + ":baseline", "-Drowdiet.accept=fresh_offender");
        assertEquals(0, accepted.exitCode, accepted.output);
        Result green = mvn("verify");
        assertEquals(0, green.exitCode, green.output);
    }

    @Test
    void failOnDegradedGatesSkippedStatements() throws Exception {
        writeFixture("", "");
        writeMigration("V1__broken.sql", "CREATE TABLE broken (id bigint,;\n");
        Result lenient = mvn("verify");
        assertEquals(0, lenient.exitCode, lenient.output);
        Result strict = mvn("verify", "-Drowdiet.failOnDegraded=true");
        assertNotEquals(0, strict.exitCode, strict.output);
        assertTrue(strict.output.contains("degraded analysis"), strict.output);
    }

    @Test
    void pgExactBackendIsSelectableViaPluginDependency() throws Exception {
        writeFixture(
                "    <configuration><parser>pg-exact</parser></configuration>\n",
                "    <dependencies><dependency><groupId>dev.rowdiet</groupId>"
                        + "<artifactId>rowdiet-jvm-pgexact</artifactId><version>" + VERSION
                        + "</version></dependency></dependencies>\n");
        writeMigration("V1__booking.sql", EXCLUDE_SQL);
        Result result = mvn("verify");
        assertEquals(0, result.exitCode, result.output);
        assertTrue(result.output.contains("rowdiet: 1 table(s) analyzed, 0 with avoidable waste"), result.output);
        String report = Files.readString(projectDir.resolve("target/rowdiet/rowdiet.json"));
        assertTrue(report.contains("\"parser\":\"pg-exact\""), report);
        assertTrue(report.contains("\"booking\""), report);
    }
}
