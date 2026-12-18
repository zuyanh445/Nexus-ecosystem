# ADR-002: M0 Core Foundation

- **Status:** Accepted
- **Date:** 2026-12-18
- **Owner:** Project owner

## Context
M0 implements the NexusCore foundation on Paper 26.3. The owner approved the
overall architecture and added corrections for database shutdown, API
classloading, minimal M0 abstractions, module metadata, configuration parsing
and licensing.

## Decisions

### Target versions
- Paper 26.3, compiled against Paper API `26.3.build.277-stable`.
- Java toolchain 25.
- Gradle 9.9.4 with Kotlin DSL and a committed wrapper.
- Group `io.github.zuyanh445.nexus`, project version `0.1.0-SNAPSHOT`, Nexus API version `0.1.0`.
- Paper API stays `compileOnly` and is not bundled.

### Projects and packaging
- Gradle projects: `nexus-api`, `nexus-common`, `nexus-paper`, `nexus-core`.
- `nexus-api` and `nexus-common` are Paper-free. `nexus-paper` is a Paper adapter library, not a plugin.
- `nexus-core` is the only deployable plugin JAR in M0. It bundles the three foundation projects and required third-party libraries.
- NexusCore uses `paper-plugin.yml`. Future gameplay modules use Paper's dependency mechanism with `load: BEFORE`, `required: true` and `join-classpath: true` to access the single `nexus-api` copy in NexusCore. Modules compile against `nexus-api` as `compileOnly` and must not bundle it. The full contract is in `docs/architecture/PACKAGING_AND_CLASSLOADING.md`.
- NexusCore registers `NexusApi` with Paper's `ServicesManager` during enable and removes it during disable.

### Minimal core contracts
- `ServiceRegistry` uses typed namespaced `ServiceKey` values, rejects duplicate identifiers and returns closeable registrations. Services are not automatically closed by the registry.
- `EventBus` is synchronous, typed and independent of Bukkit. Subscriptions are closeable. Listener runtime exceptions are isolated and reported to logging. M0 has no priority, cancellation or async event delivery.
- No gameplay modules or gameplay APIs are added in M0.

### Module metadata
- Descriptor file: `nexus-module.yml`, schema version 1.
- Fields: `schema-version`, `id`, `version`, `nexus-api`, `requires`, `optional`.
- Module ID grammar: `[a-z][a-z0-9-]{0,63}`.
- Parsing and validation use pure Java and SnakeYAML Engine, with no Paper APIs.
- Validation checks duplicate IDs, Nexus API compatibility, missing required dependencies and cycles across required and optional dependencies. Missing optional dependencies are allowed.
- M0 validates only the bundled NexusCore descriptor. Loading descriptors from separate gameplay module JARs is planned for later milestones.

### Configuration
- YAML parser: SnakeYAML Engine 3.2, Apache-2.0. It parses only plain Java values and does not construct arbitrary Java objects.
- Limits: 64 KiB config file, 64K code points, 20 collection aliases, duplicate keys rejected, exactly one YAML document.
- Config parsing and file I/O run on a dedicated background executor. No Bukkit or Paper API is called from worker threads.
- Validation is strict: required sections and fields, no unknown fields, SQLite only, relative SQLite path inside the plugin data folder with no traversal or absolute paths.
- A validated immutable snapshot is published atomically. A failed reload keeps the last-known-good snapshot. M0 has no reload command; the service supports reload for tests and later command wiring.

### Storage and shutdown
- SQLite is the only storage backend in M0. Schema version 1 creates `nexus_schema_version (version INTEGER PRIMARY KEY, applied_at TEXT NOT NULL)` and inserts one version row.
- One dedicated daemon worker thread owns the SQLite connection. Startup, schema creation, smoke check and health operations run off the server thread.
- Close stops accepting new operations, queues a close marker behind pending work and waits up to the caller's timeout. If the timeout expires, it cancels queued and active futures, closes the connection to abort active database work, interrupts the worker and waits for a short bounded grace period. Close is synchronous and idempotent, not fire-and-forget.
- NexusCore `onDisable` uses bounded waits: 1 second for the config executor and 5 seconds for SQLite, each with a 200 ms forced-stop grace period.

### Command and diagnostics
- M0 implements only `/nexus status`, registered through Paper's Brigadier lifecycle API.
- Permission: `nexus.command.status`, default `op`.
- Status reports core and API versions, server version, module metadata state, optional integration detection (`MythicMobs`, `MMOItems`) and storage state.
- Optional integrations are detected by Paper plugin name and enabled state only. No third-party API is called.

### Licensing
- No project license is selected in M0. No root `LICENSE` file is added.
- Bundled third-party notices are in `THIRD_PARTY_NOTICES.md` and `third_party/`, and are copied into the shaded JAR under `META-INF/third-party/`.
- SQLite JDBC is Apache-2.0 with its included Zentus notice. SnakeYAML Engine is Apache-2.0.
- SLF4J API is provided by Paper at runtime and is not bundled. Paper API and JUnit are not bundled.

### Staging test authorization
- The owner authorized one disposable local Paper 26.3 build 277 server for M0 staging.
- The server must be isolated in a temporary directory, bound to `127.0.0.1` and use a non-default port.
- `eula=true` is authorized only for that disposable test server. It must not be applied to any other server.
- No production server is used or modified.

## Consequences
- M0 has a small, testable foundation with no gameplay behavior.
- Paper plugins are marked experimental in Paper documentation. Staging verification is required for each target Paper update.
- Cross-plugin `join-classpath` behavior is documented now but cannot be verified until the first gameplay module exists.
- SQLite schema migrations, MySQL, reload commands and gameplay tables remain future work.
- The project still needs an owner-approved license before public distribution.
