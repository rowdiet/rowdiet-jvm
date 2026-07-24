# rowdiet-jvm — rowdiet for the JVM

In-process rowdiet (the Postgres column-tetris linter, its own repo) for the JVM: a core
library wrapping the rowdiet wasm module in
[Chicory](https://chicory.dev) (pure JVM — **no native binaries, no per-platform artifacts,
Java 11+**), with thin adapters per consumer. Layered like Flyway/ArchUnit/Testcontainers: the
engine is a library; plugins stay thin (the Gradle adapter jar is ~24 KB).

## Modules

| Module | Coordinates | Status |
|---|---|---|
| `core` | `dev.rowdiet:rowdiet-jvm` | v1 — engine, typed result model, JUnit gate |
| `gradle-plugin` | `dev.rowdiet.rowdiet` (plugin id) | v1 — `rowdietCheck` wired into `check` |
| `pgexact` | `dev.rowdiet:rowdiet-jvm-pgexact` | v1 — opt-in exact-grammar backend (libpg_query) |
| `maven-plugin` | `dev.rowdiet:rowdiet-maven-plugin` | v1 — the same gate as a mojo, bound to `verify` |
| `flyway` | `dev.rowdiet:rowdiet-flyway` | planned — `BEFORE_MIGRATE` Flyway `Callback` |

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
analysis JSON (the same fields the CLI's `--format json` emits, compact with an added `parser`
field) to `build/reports/rowdiet/rowdiet.json`. The task is cacheable and
configuration-cache-safe; without any `*.sql` input it is `NO-SOURCE`. GitHub annotations and the
job summary are emitted on runs where the task actually executes — a content change re-runs it,
but a cache hit or up-to-date run produces neither.

### Baseline: adopting rowdiet on an existing schema

A mature project usually has tables whose layout is already applied and not worth a rewrite.
`rowdietBaseline` freezes that debt into a committed `rowdiet-baseline.json` (same format the
CLI's `--baseline` reads and writes):

```sh
./gradlew rowdietBaseline                      # record every table currently over the gate
./gradlew rowdietBaseline --accept=documents   # surgically refresh one entry (one-line diff)
```

With the file present, `rowdietCheck` gates the delta instead of the world: baselined tables
pass at their recorded allowance, new tables must meet `failOver`, exceeding an allowance fails
(`regression`, or `grown since baseline` when columns were appended), and a non-append layout
change expires the entry — allowances are pinned to each table's layout signature, so accepted
debt never silently covers a rewritten table. Improvements are reported as ratchet
opportunities and only ever tightened explicitly; orphaned and expired entries are warned about
and vanish on the next `rowdietBaseline`. In tests:
`RowdietConfig.builder().baseline(Baseline.read(path))`.

### GitHub Actions

Zero configuration: when `rowdietCheck` runs under GitHub Actions it emits workflow-command
annotations — failing verdicts as `::error` on the migration file and line, accepted debt and
skipped statements as `::warning`, other notes as `::notice` — and appends the full verdict
table to the job summary. Paths are made repo-root-relative against `GITHUB_WORKSPACE`, so
annotations land on PR diffs in monorepo layouts too. Annotations are budgeted to the runner's
cap of 10 per severity per step (beyond it the runner drops them silently); the job summary
always carries the complete report. No token and no `permissions:` block — this works in fork
PRs. Control it via `rowdiet { githubOutput = "auto" | "on" | "off" }` (convention `auto`).

### pg-exact backend

The default backend is the pure-Rust sqlparser build; a small share of PostgreSQL-specific DDL
(e.g. `EXCLUDE USING gist` constraints) is skipped and loudly reported. The `pg-exact` backend —
the real PostgreSQL grammar via libpg_query, compiled into a second wasm module — parses
everything. Opt in by putting `dev.rowdiet:rowdiet-jvm-pgexact` on the build classpath and
selecting it:

```kotlin
rowdiet {
    parser = "pg-exact"
}
```

Cost: PostgreSQL's two bison parser functions exceed the JVM's 64 KB method limit and run in
Chicory's interpreter (everything else is precompiled; still no ASM, same four Chicory jars).
Statement parsing is roughly an order of magnitude slower than sqlparser — a 494-file history
analyzes in ~3 s instead of ~1 s including JVM start, and Gradle's up-to-date checks make the
steady-state cost zero either way. In tests: `RowdietConfig.builder().parser("pg-exact")`.

## Maven

```xml
<plugin>
  <groupId>dev.rowdiet</groupId>
  <artifactId>rowdiet-maven-plugin</artifactId>
  <version>0.1.0</version>
  <executions>
    <execution><goals><goal>check</goal></goals></execution>
  </executions>
</plugin>
```

`rowdiet:check` binds to `verify` with the same semantics as the Gradle task: default dir
`src/main/resources/db/migration`, a committed `rowdiet-baseline.json` honored when present,
the raw analysis JSON under `target/rowdiet/`, GitHub Actions annotations plus a job summary
when running in CI, and `-Drowdiet.skip=true` to bypass. Write or update the baseline with
`mvn dev.rowdiet:rowdiet-maven-plugin:0.1.0:baseline` (surgical accepts via
`-Drowdiet.accept=<table>[,<table>]`). The pg-exact backend needs a `<dependencies>` entry for
`rowdiet-jvm-pgexact` on the plugin plus `<parser>pg-exact</parser>` in its configuration.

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
- Each call runs a fresh module instance, so the API is thread-safe and state-free. The wasm
  module itself is loaded once and cached; the first analysis pays a ~150 ms class-loading warmup,
  later calls are ~2 ms each.
- Differential check against the rowdiet CLI over a private 80-directory / 1,950-file migration
  corpus, per backend: identical per-table signatures (natts, tier, avoidable bytes/row,
  ignored/incomplete, assumed types), note kinds, and gate decisions — 486 table reports with
  sqlparser, 505 with pg-exact (the extra 19 are tables sqlparser skips).
- The pg-exact module carries real wasm exception handling (PostgreSQL's `ereport` error path);
  the build-time-compiled machine round-trips it correctly (bad SQL becomes a
  `skipped_statement` note, never a crash). Its precompile step pins the interpreter-fallback
  count to exactly the two oversized parser functions — any drift fails the build.
- Version pins: Chicory **1.7.5**. The sqlparser precompile must stay fallback-free; re-verify
  wasm exception-handling support on every Chicory bump (the newer Redline compiler backend
  lacks it) before bumping the pg-exact module.

## Building

The wasm artifact comes from the rowdiet Rust repo (a sibling checkout for now; a release
artifact once rowdiet publishes):

```sh
./scripts/fetch-wasm.sh          # builds the sqlparser-only module in ROWDIET_REPO (default ~/projs/rowdiet) and stages it
./scripts/fetch-wasm-pgexact.sh  # same for the pg-exact module; needs a wasi-sdk (WASI_SDK env, C toolchain)
./gradlew build                  # precompiles both modules, runs unit tests and the TestKit functional tests
```

Building the modules from source needs Rust 1.88+ with the `wasm32-wasip1` target; CI builds
them at the ref pinned in `scripts/rowdiet.ref`.

Nothing is published yet; everything is local.

License: MIT OR Apache-2.0.
