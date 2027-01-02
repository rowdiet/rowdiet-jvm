# Changelog

## 0.2.2

Adopts rowdiet **v0.2.2**. The settings stay the same.

- The plugins can move the columns in your files: `./gradlew :rowdietCheck --fix-after=141` or
  `mvn rowdiet:check@default -Drowdiet.fixAfter=141`. The version is the newest one that has run in production, or
  `none`. When rowdiet can make an edit, the report of a failed check names this command.
- Library: `Rowdiet.fixSources` makes the same edits in memory. `RowdietConfig.shownAs` replaces the third argument of
  `analyzeSources`, which only build plugins need.

Fixed:

- Maven: when the shade plugin wrote its reduced POM into `target`, the check looked for the migrations there, found
  none and passed.

## 0.2.1

Adopts rowdiet **v0.2.1**. The settings stay the same.

- `rowdiet.json` and `json()` have the edit of a finding: its place in the file, in bytes of UTF-8, and the new text.

Fixed:

- A generated column could land above the column that it uses. Postgres refuses that order.
- The fix missed most SQL that uses the columns by position, such as `SELECT *` in a view or `RETURNS SETOF t`. It now
  names up to three places to check.
- Nothing was checked behind a `--` comment that ends with a lone carriage return. A file with such line ends can give
  new findings.

## 0.2.0

Adopts rowdiet **v0.2.0**.

- The check looks at what each migration adds: new tables, and the columns added to existing ones. `after = "133"`
  leaves out the migrations that have run already and replaces the baseline file.
- A finding names the columns to move, and is worth at least 3 bytes per row on the page. Postgres rounds every row up
  to 8 bytes, which 0.1 did not count.
- `rowdiet-jvm` and both plugins read SQL with the grammar of PostgreSQL, in less space than before. The add-on
  `rowdiet-jvm-pgexact` ends with 0.1.
- Gone: `rowdietBaseline` and the Maven goal `baseline`, `baselineFile`, `failOver`, `failOnDegraded`, `githubOutput`,
  `parser`, and the table in the summary of a GitHub job. The findings still show next to the migration.
- `migrationDirs` has to name folders with migrations. Before, a folder that was not there passed without a word.
- The grammar of PostgreSQL takes a little longer than the default parser of 0.1: about 2 seconds for 1,000 migrations.
- The module runs on [Endive](https://endive.run), a fork of Chicory, so the dependencies have the group
  `run.endive`.
- Gradle: a `RowdietCheckTask` of your own checks a second sequence of versions. The task no longer uses the build
  cache, and a run with warnings is never up to date, so the warnings stay visible. The plugin needs Gradle 8.8 or
  later, as before.
- Gradle: the plugin brings the tasks `check`, `build`, `assemble` and `clean`. A script that registers one of them
  has to use `tasks.named` instead.
- Library: `Analysis.status()` replaces the table, gate and note classes. `text()` holds the report, `githubCommands()`
  the annotations and `json()` everything else, with the version. `RowdietConfig.defaults()` replaces the builder, and
  `after` and `assumeTypes` set its two options. `RowdietAssert` also fails when rowdiet cannot read a table.
  `RowdietBackend` and the methods that only the plugins need are gone, and so is `rowdietVersion()`.

Fixed:

- The build failed with `unreachable` when a migration changed a table with a statement that rowdiet cannot read, for
  example `ALTER COLUMN … SET STORAGE`.
- Gradle did not see migrations in subfolders: the check passed, or stayed up to date after a change.
- Gradle: in a project without another plugin, `check` did not run `rowdietCheck`.
- A folder of migrations that is itself a link counted as empty.
- A convention plugin in Kotlin did not compile with Gradle 8.8 to 9.0.
- A very long `UNION ALL` in one statement stopped the check with `call stack exhausted`.

## 0.1.2

Adopts rowdiet engine **v0.1.4**.

### Engine (rowdiet v0.1.4)
- **Fix (false negative):** tables that could not be fully modeled — unexpanded `LIKE` / `INHERITS` /
  typed (`OF type`) tables — were scored `tier=exact` + `pass`, indistinguishable from a clean table.
  They now come back `tier=unknown`, `natts=0`, gate verdict `incomplete` (non-failing by default;
  `--fail-on-degraded` / `failOnDegraded = true` escalates).
- **Feature:** a same-run `CREATE TABLE t (LIKE src)` now expands from `src` when `src` was analyzed
  earlier in the run, so partition/template tables model the real layout instead of landing incomplete.

### JVM
- Parser widened for the two new envelope values (`tier="unknown"`, gate `verdict="incomplete"`); pinned
  by `EnvelopeWideningTest` so they stay covered regardless of what a corpus happens to contain.
- `TextReport`: the `— enable failOnDegraded to gate on this` advice is suppressed when the flag is
  already on; the `degraded: … N table(s) incomplete` aggregate line itself is always shown.

### ⚠️ Upgrading is NOT baseline-neutral
v0.1.4 now models `LIKE` / `INHERITS` / typed tables that were previously invisible, so upgrading
surfaces `*_template` tables as **new violations** — proportional to how many you have (pg_partman etc.).
Each inherits its source table's padding: pre-existing debt becoming visible, not a regression.
**Regenerate baselines as part of the upgrade** (`./gradlew rowdietBaseline`), commit them, and do NOT
upgrade with the gate already required/blocking (it will go red repo-wide until you regen).

## 0.1.1

Gradle plugin: Configuration Cache compatibility declaration; dual `MIT OR Apache-2.0` license in the
published POMs. Engine unchanged (rowdiet v0.1.3, additive-only — no wasm/envelope change).

## 0.1.0

Initial release: pure-JVM (Chicory build-time AOT) consumption of rowdiet's wasm, Gradle plugin
(`dev.rowdiet.rowdiet`) and Maven plugin, on Maven Central + the Gradle Plugin Portal. Engine rowdiet
v0.1.2.
