# Lifecycle

**Status: Approved requirements; M0 core lifecycle implemented.**

NexusCore and every module JAR follow Paper's documented plugin lifecycle. Do not instantiate, force-enable or force-disable other Paper plugins.

## M0 NexusCore lifecycle
1. Paper loads NexusCore from `paper-plugin.yml` and calls `onEnable` on the server thread.
2. NexusCore captures server version and optional plugin states, creates services/events, registers `NexusApi` with Paper's `ServicesManager`, registers the `nexus.command.status` permission and registers `/nexus status` through Paper's Brigadier lifecycle API.
3. Module metadata loading, config loading/validation and SQLite initialization run asynchronously. `/nexus status` reports `loading`/`initializing` until they finish.
4. On a config or storage failure, NexusCore stays enabled in a degraded state and reports the failure in `/nexus status`. It never claims storage is ready when initialization failed.
5. On `onDisable`, NexusCore closes the event bus and service registry, closes the config executor with a bounded wait, closes SQLite with a bounded wait, removes the permission and unregisters the Paper service. Shutdown is synchronous with bounded waits, not fire-and-forget.
6. Paper owns plugin command cleanup on disable.

## Conceptual module states for later milestones
discovered → metadata validated → dependencies checked → initialized → enabled → active → disabling → disabled/failed. Exact implementation must respect Paper lifecycle.

Each module owns and cleans up its listeners, tasks, services, registry entries, commands, executors, caches and storage resources. Required dependency missing: dependent module does not enable. Optional integration missing: adapter stays disabled while Nexus continues. Invalid config: retain last-known-good snapshot. Storage outage: follow explicit degradation policy and never claim persistence succeeded.

Config reload is not plugin reload. Document restart-required changes; do not emulate unsafe full plugin reload behavior.
