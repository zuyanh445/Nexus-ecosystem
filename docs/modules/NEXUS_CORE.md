# NexusCore Specification

**Status: Partially implemented (M0 foundation).**

## Implemented in M0
- Paper plugin entry point using `paper-plugin.yml` and Paper 26.3.
- Public `NexusApi` facade registered with Paper's `ServicesManager`.
- Minimal typed `ServiceRegistry` with duplicate rejection and closeable registrations.
- Minimal synchronous typed `EventBus` with closeable subscriptions and listener exception isolation.
- Module metadata schema version 1 parsing and dependency validation, independent of Paper. M0 validates the bundled `nexus-core` descriptor only.
- Strict configuration loading and validation on a background executor. Failed reloads keep the last-known-good snapshot.
- SQLite storage backend with schema version 1, schema initialization, smoke check and bounded deterministic shutdown. The SQLite worker starts on `initialize()`; startup failures complete the initialization future exceptionally. Pending queues in `SqliteStorage` and `BoundedSerialExecutor` are bounded (default capacity 64) and reject full-queue submissions with `RejectedExecutionException`.
- `/nexus status` with permission `nexus.command.status` (default `op`).
- Optional integration detection by Paper plugin name and enabled state for `MythicMobs` and `MMOItems`.
- Bounded cleanup of services, events, executors, SQLite connection and Paper service/permission registrations during disable.

## Planned
- `/nexus version`, `/nexus reload [module|all]` and `/nexus debug`.
- Loading and validating descriptors from separate gameplay module JARs.
- Shared registries and IDs beyond module metadata.
- Scheduler/resource ownership helpers.
- MySQL/MariaDB storage and schema migrations.
- Gameplay data access contracts.

## Responsibilities
Paper plugin entry point; core service registry; typed event infrastructure; module metadata/dependency validation; config loading/validation/reload; storage abstraction; shared registries and IDs; scheduler/resource ownership helpers; permissions/commands; integration detection; logging and diagnostics.

Gameplay rules such as boss mechanics, item formulas and quest logic belong in their modules, not Core.

## API requirements
Expose interfaces, not mutable internals; document thread-safety/lifecycle validity; prefer constructor injection; version API separately from implementation.

## M0 limitations
- Only `/nexus status` is implemented. Config reload exists as a service API for tests and later command wiring; there is no reload command yet.
- Only SQLite is supported. No gameplay tables exist.
- Paper plugins are marked experimental by Paper. Staging verification is required for each target Paper update.
- Cross-plugin `join-classpath` access is documented but not yet exercised by a gameplay module.
- No project license has been selected yet.
