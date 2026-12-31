# rowdiet-jvm: rowdiet for Gradle, Maven and JUnit

[rowdiet](https://github.com/rowdiet/rowdiet) reads your Postgres migrations, without a database, and
finds the columns whose order wastes space in every row. This repository runs it inside the JVM, on
Java 11 or later. There is no native binary to install.

## Gradle

```kotlin
plugins {
    id("dev.rowdiet.rowdiet") version "0.2.0"
}
```

The plugin needs Gradle 8.8 or later. `check` now runs `rowdietCheck`. The task reads the folder
`src/main/resources/db/migration` and fails when columns should move:

```
Execution failed for task ':rowdietCheck'.
> src/main/resources/db/migration/V2__add_payment.sql:1: payment wastes about 8 bytes per row
      fix: move disputed above amount

  Postgres pads columns to align them, so their order changes the size of the rows (https://rowdiet.dev). Reordering is free until the migration has run in production.
  To keep an order, add a comment to the statement: -- rowdiet:ignore <reason>
  If these migrations have run in production already, leave them out: rowdiet { after = "2" }
```

You set `after` once, on the day you start. The older files teach rowdiet your tables, and the later
ones are checked. All settings are optional. A folder that you name must hold migrations, so a typo is
noticed. In a build with several modules, name it only in the modules that have it.

```kotlin
rowdiet {
    after = "133"                             // the newest migration that has run in production
    migrationDirs.setFrom("db/migration")     // several folders form one sequence of versions
    assumeTypes.put("ean13", "fixed:8:d")     // describes a type that rowdiet does not know
}
```

A table that rowdiet cannot read, or a type that it does not know, gives a warning, and the check goes on.
The [limits](https://github.com/rowdiet/rowdiet#limits) name the reasons.

The task writes everything it knows to `build/reports/rowdiet/rowdiet.json`.

If two folders count their versions on their own, register a task for the second one. `check` runs it, too:

```kotlin
tasks.register<dev.rowdiet.gradle.RowdietCheckTask>("rowdietCheckLedger") {
    migrationDirs.setFrom("src/main/resources/db/ledger")
    after = "7"
}
```

## Maven

```xml
<plugin>
  <groupId>dev.rowdiet</groupId>
  <artifactId>rowdiet-maven-plugin</artifactId>
  <version>0.2.0</version>
  <configuration>
    <after>133</after>
  </configuration>
  <executions>
    <execution><goals><goal>check</goal></goals></execution>
  </executions>
</plugin>
```

`check` runs in the `verify` phase and has the same settings. `-Drowdiet.skip=true` turns it off for
one run. A second sequence of versions needs an execution of its own:

```xml
<execution>
  <id>ledger</id>
  <goals><goal>check</goal></goals>
  <configuration>
    <migrationDirs><dir>src/main/resources/db/ledger</dir></migrationDirs>
    <after>7</after>
    <reportFile>${project.build.directory}/rowdiet/ledger.json</reportFile>
  </configuration>
</execution>
```

## GitHub Actions

Both plugins show the findings next to the migration in the pull request. This needs no setting and no
token.

## JUnit

```java
// testImplementation("dev.rowdiet:rowdiet-jvm:0.2.0")
@Test
void migrationsWasteNoSpace() {
    RowdietAssert.noAvoidablePadding(
            RowdietConfig.builder().after("133").build(), Path.of("src/main/resources/db/migration"));
}
```

A passing test hides warnings, so this one also fails when rowdiet cannot read a table or does not know a
type. To accept a warning, add `-- rowdiet:ignore <reason>` to the statement, or describe the type with
`assumeType`. `Rowdiet.analyze` returns the findings as objects.

If your migrations are not in the resources, Gradle does not know that the test reads them, and skips it after
a change. Name the folder in the build script: `tasks.test { inputs.dir("db/migration") }`.

## Upgrade from 0.1

1. Delete the baseline files. Remove `baselineFile`, `failOver`, `failOnDegraded`, `githubOutput`, `parser`
   and the add-on `rowdiet-jvm-pgexact` from your build. `rowdietBaseline` is gone, too. The plugins and
   `rowdiet-jvm` read SQL with the grammar of PostgreSQL now.
2. If a parent project sets `migrationDirs` for all of its modules, set it in the modules with migrations
   instead. A folder that is not there was skipped before and is an error now.
3. The Gradle plugin brings the tasks `check`, `build`, `assemble` and `clean`. If your script registers one of
   them itself, write `tasks.named("check") { … }` there instead, or `tasks.named<Delete>("clean") { … }`.
4. Raise the version, and run `./gradlew rowdietCheck --continue` or `mvn verify -fn`. Each module whose old
   migrations have findings prints the `after` line that it needs. Two kinds of modules get no such line. If two
   folders use the same version numbers, give each one a check of its own, as shown above. If the files have no
   versions, use the comment. It also keeps an order in a new migration.
5. Scripts that read `rowdiet.json` find the results in `analysis.findings`.

Nothing replaces `failOnDegraded`. The plugins warn about a table that rowdiet cannot read, and the JUnit
assertion fails.

## How it works

- The WebAssembly build of rowdiet is compiled to JVM classes when this library is built, with
  [Chicory](https://chicory.dev). At runtime there is no code generation.
- The two largest functions of the PostgreSQL parser exceed the 64 KB limit of a JVM method and run in
  Chicory's interpreter. The build fails when any other function would.
- Each call uses a fresh instance of the module, so the library is thread-safe and keeps no state.

## Build

```sh
ROWDIET_RELEASE_TAG=v0.2.0 ./scripts/fetch-wasm.sh   # downloads the module of a release
./gradlew build
```

The download needs the GitHub CLI (`gh`). Without `ROWDIET_RELEASE_TAG` the script builds the module from a
checkout of rowdiet (`ROWDIET_REPO`). CI uses the release in `scripts/rowdiet.ref`.

## License

MIT OR Apache-2.0.
