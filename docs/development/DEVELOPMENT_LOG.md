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

Future entries record date, branch/commit or PR, changes, tests actually run, results, docs updated and limitations.
