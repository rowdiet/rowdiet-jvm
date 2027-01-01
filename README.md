# rowdiet-jvm: rowdiet for Gradle, Maven and JUnit

[rowdiet](https://github.com/rowdiet/rowdiet) reads your Postgres migrations, without a database, and
finds the columns whose order wastes space in every row. This repository runs it inside the JVM, on
Java 11 or later. There is no native binary to install.

## Gradle

```kotlin
plugins {
    id("dev.rowdiet.rowdiet") version "0.2.1"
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
  If no migration after 1 has run in production, let rowdiet make the edits: ./gradlew :rowdietCheck --fix-after=1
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
  <version>0.2.1</version>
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

## Let rowdiet move the columns

When rowdiet can make an edit, the report of a failed check names the command for it:

```
$ ./gradlew :rowdietCheck --fix-after=1
fixed src/main/resources/db/migration/V2__add_payment.sql:1: move disputed above amount
Code in other places that uses these columns by position (INSERT without column names, SELECT *) needs the new order.
ok: 2 new tables in 2 migrations
```

In Maven it looks like this: `mvn rowdiet:check@default -Drowdiet.fixAfter=1`. The name behind the `@` is the id of the
execution.

The command names the module and, in Maven, the profiles of your POMs that you have switched on. It leaves out your
other options, because they can hold a password. If one of them chooses the migrations, add it, for example
`-Pdb=ledger` in Gradle or `-Ddb=ledger` in Maven.

The run first moves the columns in the migrations after this version, and then it checks. A migration that has run must
not change. So make sure that the version is the newest one that has run in production, or `none`. The `after` of your
build is usually older.

Each check has its own versions, so make the edits for one check at a time. The command names it with the path of the
task in Gradle, and with the folder of the module (`-f`) and the id in Maven. Run it alone, and build after it. A build
in the same command can still pack the old files.

Some edits are left to you, and the report still names them. The [README of rowdiet][fix] says more about the edits, and
what to do about the checksums of your migration tool.

[fix]: https://github.com/rowdiet/rowdiet#let-rowdiet-move-the-columns

## GitHub Actions

Both plugins show the findings next to the migration in the pull request. This needs no setting and no
token.

## JUnit

```java
// testImplementation("dev.rowdiet:rowdiet-jvm:0.2.1")
@Test
void migrationsWasteNoSpace() {
    RowdietAssert.noAvoidablePadding(
            RowdietConfig.defaults().after("133"), Path.of("src/main/resources/db/migration"));
}
```

A passing test hides warnings, so this one also fails when rowdiet cannot read a table or does not know a
type. To accept a warning, add `-- rowdiet:ignore <reason>` to the statement, or describe the type with
`assumeTypes`.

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
  [Endive](https://endive.run). At runtime there is no code generation.
- Functions of the PostgreSQL parser that are too large for a JVM method are split into smaller ones.
- Each call uses a fresh instance of the module, so the library is thread-safe and keeps no state.

## Build

```sh
./gradlew build
./gradlew build -Prowdiet.module=rowdiet_wasm.wasm   # with a module that is not released yet
```

`gradle/libs.versions.toml` names the release of rowdiet. Gradle downloads its module. The recipe for a module of your
own is in [wasm/README.md](https://github.com/rowdiet/rowdiet/blob/main/wasm/README.md) there.

## License

MIT OR Apache-2.0.
