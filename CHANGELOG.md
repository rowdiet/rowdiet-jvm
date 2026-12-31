# Changelog

## Unreleased

- **Fix (Gradle):** `rowdietCheck` sees migrations in subfolders such as `db/migration/2026`. When all of them lie in
  subfolders, it checked nothing and passed. Their old findings show now, so run `./gradlew rowdietBaseline` after the
  upgrade.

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
