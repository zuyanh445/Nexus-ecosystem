# Lifecycle

**Status: Approved requirements; implementation pending.**

NexusCore and every module JAR follow Paper's documented plugin lifecycle. Do not instantiate, force-enable or force-disable other Paper plugins.

Conceptual Nexus module states: discovered → metadata validated → dependencies checked → initialized → enabled → active → disabling → disabled/failed. Exact implementation must respect Paper lifecycle.

Each module owns and cleans up its listeners, tasks, services, registry entries, commands, executors, caches and storage resources. Required dependency missing: dependent module does not enable. Optional integration missing: adapter stays disabled while Nexus continues. Invalid config: retain last-known-good snapshot. Storage outage: follow explicit degradation policy and never claim persistence succeeded.

Config reload is not plugin reload. Document restart-required changes; do not emulate unsafe full plugin reload behavior.
