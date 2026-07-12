# rowdiet-jvm — rowdiet for the JVM

In-process rowdiet (the Postgres column-tetris linter, its own repo) for the JVM: a core
library wrapping the rowdiet wasm module in
[Chicory](https://chicory.dev) (pure JVM — **no native binaries, no per-platform artifacts,
Java 11+**), with thin adapters per consumer. Layered like Flyway/ArchUnit/Testcontainers: the
engine is a library; plugins stay thin (the Gradle adapter jar is 16 KB).

## Modules

| Module | Coordinates | Status |
|---|---|---|
| `core` | `dev.rowdiet:rowdiet-jvm` | v1 — engine, typed result model, JUnit gate |
| `gradle-plugin` | `dev.rowdiet.rowdiet` (plugin id) | v1 — `rowdietCheck` wired into `check` |
| `flyway` | `dev.rowdiet:rowdiet-flyway` | planned — `BEFORE_MIGRATE` Flyway `Callback` |
| `maven-plugin` | `dev.rowdiet:rowdiet-maven-plugin` | planned — same gate as a mojo |

## Gradle

```kotlin
plugins {
    id("dev.rowdiet.rowdiet") version "0.1.0"
}

rowdiet {
    migrationDirs.setFrom("src/main/resources/db/migration") // default (Flyway convention)
    failOver = 0                            // fail above this many avoidable bytes/row (default 0)
    assumeTypes.put("mytype", "varlena:d")  // teach types the catalog does not know
}
```

`rowdietCheck` runs as part of `check`: it analyzes every `*.sql` under each migration directory
in Flyway version order, prints the table-by-table report when the gate trips, and writes the raw
analysis JSON (the CLI's `--format json` envelope) to `build/reports/rowdiet/rowdiet.json`. The
task is cacheable and configuration-cache-safe; without any `*.sql` input it is `NO-SOURCE`.

## JUnit guard (no plugin needed)

```java
// testImplementation("dev.rowdiet:rowdiet-jvm:0.1.0")
@Test
void migrationsHaveNoAvoidablePadding() {
    RowdietAssert.noAvoidablePadding(Path.of("src/main/resources/db/migration"));
}
```

Fails with the full report when any non-ignored table has avoidable padding.
`RowdietConfig` carries `failOver` and `assumeTypes`; `Rowdiet.analyze(...)` returns the typed
model (`Analysis` → `TableReport` → columns, order stats, notes) plus the raw JSON verbatim.

## How it works

- The **sqlparser-only** rowdiet wasm module (a wasip1 reactor) is precompiled to JVM classes at
  build time by Chicory's build-time compiler with `--interpreter-fallback=FAIL`; the core jar
  (~1.1 MB) ships those classes plus the module's `.meta`. Runtime dependencies are the four
  Chicory jars (~430 KB) — no ASM, no interpreter, no runtime codegen.
- Each call instantiates a fresh module (~100 ms), so the API is thread-safe and state-free.
- Differential check against the rowdiet CLI over a private 80-directory / 1,950-file migration
  corpus: identical per-table signatures (natts, tier, avoidable bytes/row, ignored/incomplete,
  assumed types), note kinds, and gate decisions in all 486 table reports.
- Version pins: Chicory **1.7.5**. The precompile step must stay fallback-free; re-verify wasm
  exception-handling support on every Chicory bump before touching the **pg-exact** module
  variant (a proven opt-in, not shipped in v1).

## Building

The wasm artifact comes from the rowdiet Rust repo (a sibling checkout for now; a release
artifact once rowdiet publishes):

```sh
./scripts/fetch-wasm.sh   # builds the sqlparser-only module in ROWDIET_REPO (default ~/projs/rowdiet) and stages it
./gradlew build           # precompiles the module, runs unit tests and the TestKit functional tests
```

Nothing is published yet; everything is local.

License: MIT OR Apache-2.0.
