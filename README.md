# rowdiet-jvm — rowdiet for the JVM

In-process rowdiet (the Postgres column-tetris linter, its own repo) for the JVM: a core
library wrapping the rowdiet wasm module in [Chicory](https://chicory.dev) (pure JVM — **no
native binaries, no per-platform artifacts, Java 11+**), with thin adapters per consumer.
Layered like Flyway/ArchUnit/Testcontainers: the engine is a library; plugins stay thin.

## Planned modules

| Module | Coordinates (planned) | What |
|---|---|---|
| `core` | `dev.rowdiet:rowdiet-jvm` | Chicory-embedded wasm engine, typed result model, gate API (`analyze(dirs) -> Analysis`, `assertNoAvoidablePadding(...)` for plain JUnit guard tests) |
| `gradle-plugin` | `dev.rowdiet.rowdiet` (plugin id) | `rowdietCheck` task wired into `check`; `rowdiet { migrationDirs; failOver; assumeTypes }` DSL; configuration-cache-safe |
| `flyway` | `dev.rowdiet:rowdiet-flyway` | `BEFORE_MIGRATE` Flyway `Callback` — Flyway's only in-process hook surface |
| `maven-plugin` | `dev.rowdiet:rowdiet-maven-plugin` | same gate as a mojo |

The JUnit guard needs no dedicated module — `core` exposes a plain assert, so a three-line test
mirrors the refinery `#[test]` guard in the Rust repo's README.

## Status

Design settled, implementation pending. Feasibility has been verified end-to-end:

- Chicory **1.7.5** runs the rowdiet wasip1 reactor, including the pg-exact module with real
  wasm exception handling (PostgreSQL's sigsetjmp error path fires and is caught in-wasm).
- v1 plan: the **sqlparser-only** wasm build (EH-free) **compiled to JVM classes at build time**
  (`chicory-compiler`), shipped as classes + ~430 KB of Chicory runtime — instantiate ~96 ms, a
  1,950-file migration corpus linted in ~2 s. pg-exact stays an opt-in.
- Version pins: Chicory 1.7.5; ASM exactly 9.9.1 if the runtime compiler is used;
  `--interpreter-fallback=FAIL` in the precompile step. Re-verify exception-handling support on
  every Chicory bump (Chicory's newer compiler backend lacks it).
- The wasm artifact comes from the rowdiet Rust repo (a sibling checkout for now; a release
  artifact once rowdiet publishes).

License: MIT OR Apache-2.0.
