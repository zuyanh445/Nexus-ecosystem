# Development Log

## 2026-12-17 — Architecture baseline
- Established independent modular ecosystem named Nexus Ecosystem.
- Approved separate module JARs with shared NexusCore.
- Approved hybrid storage: YAML/JSON definitions, SQLite/MySQL runtime data, Paper PDC metadata.
- Set broad compatibility/migration goal for MythicMobs, MMOItems, MythicLib and selected integrations.
- Established module catalog and priorities: Core → Skills → Combat → Mobs → Items → compatibility → expansion.
- Created initial architecture documentation on branch docs-initial-architecture.
- No plugin implementation or runtime compatibility is claimed yet.

## 2026-12-18 — M0 NexusCore foundation
- Branch: `feature/m0-core-foundation`.
- Implemented `nexus-api`, `nexus-common`, `nexus-paper` and `nexus-core`; NexusCore is the only deployable Paper plugin JAR.
- Added module metadata schema v1 parsing/validation, bounded YAML support, config validation with last-known-good reload, service registry, event bus, bounded async executors, SQLite storage schema v1 and `/nexus status` diagnostics.
- Added unit tests (65 total), CI workflow, packaging/classloading contract, ADR-002 and third-party notices. No project license was chosen.
- Tests run: `./gradlew test --no-daemon --console=plain` (65 passed); `./gradlew build --no-daemon --console=plain` (passed); `./gradlew :nexus-core:shadowJar --no-daemon --console=plain` (passed).
- Staging: Paper 26.3-277 (`26.3.build.277-stable`) on Java 25.0.5.1+2, local disposable server at `127.0.0.1:25599`. NexusCore loaded and enabled, module metadata valid, SQLite ready (schema v1), `nexus status` reported versions/integrations/storage, and `stop` logged clean runtime shutdown. `plugins/NexusCore/config.yml` and `plugins/NexusCore/data/nexus.db` were created; no plugin errors were logged.
- Limitations: command was run from the server console, not by an in-game player; no gameplay module exists yet to verify cross-plugin classloading; SQLite smoke test only; no production deployment.

## 2026-12-18 — PR #3 review fixes
- Branch: `feature/m0-core-foundation`; commit `031ac38`. PR #3 was already merged into `main` (`a1e1100`) before these fixes landed; a follow-up PR #4 was opened from the same branch so CI could run and the fixes are tracked.
- `gradlew` is committed with Git mode `100755` (it was `100644` on `main`).
- `BoundedSerialExecutor` and `SqliteStorage` now use bounded pending queues (default capacity 64). Submissions beyond capacity fail with `RejectedExecutionException` naming the capacity and task/operation. One extra queue slot is reserved for the close marker so a full queue can still drain on shutdown.
- `SqliteStorage` no longer starts its worker in the constructor. `initialize()` creates the initialization state and future before starting the worker. Connection or schema failures complete the initialization future exceptionally. Close before initialization is safe. Close racing initialization rejects initialization deterministically. Worker termination completes or cancels active and queued futures.
- Added regression tests for queue saturation/rejection, full-queue drain on close, close timeout cancellation, connection open failure, immediate initialization, close before initialization, shutdown racing initialization, and worker termination with pending futures.
- Build: `./gradlew clean build --no-daemon --console=plain` on Java 25.0.5.1+2 passed with 75 tests (28 `nexus-common`, 47 `nexus-core`; 0 failed, 0 skipped).
- Shaded JAR `nexus-core/build/libs/nexus-core-0.1.0-SNAPSHOT.jar` verified: contains `nexus-api`, `nexus-common`, `nexus-paper`, `nexus-core`, one `io/github/zuyanh445/nexus/api/NexusApi.class`, SQLite JDBC, relocated SnakeYAML Engine under `io/github/zuyanh445/nexus/libs/snakeyaml/`, `META-INF/services/java.sql.Driver` = `org.sqlite.JDBC`, and third-party notices under `META-INF/third-party/`; no SLF4J classes and no unrelocated `org/snakeyaml/` entries.
- Staging smoke test re-run on local disposable Paper 26.3-277 on Java 25.0.5.1+2 at `127.0.0.1:25599`: NexusCore loaded and enabled, metadata valid, SQLite ready (schema v1), `nexus status` reported core/API/server versions, modules, optional integrations and storage, and `stop` logged `NexusCore runtime stopped cleanly` and `NexusCore disabled.` `plugins/NexusCore/config.yml` and `plugins/NexusCore/data/nexus.db` were created; no Nexus errors were logged.
- GitHub Actions: run 50348159193 for commit `031ac38` completed with success (`Build and test` step success), https://github.com/zuyanh445/Nexus-ecosystem/actions/runs/50348159193. Earlier runs for `93d324e` and `main` `a1e1100` failed on `./gradlew: Permission denied` because `main` still has mode `100644`; merging PR #4 brings the mode fix to `main`.
- Docs updated: `STORAGE_DESIGN.md`, `NEXUS_CORE.md`, `TESTING_STRATEGY.md`, this log.
- Limitations: no gameplay module exists to verify cross-plugin classloading; command was run from the server console, not by an in-game player; SQLite smoke test only; PR #4 was not merged; no production deployment.

Future entries record date, branch/commit or PR, changes, tests actually run, results, docs updated and limitations.
