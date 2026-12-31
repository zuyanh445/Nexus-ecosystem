# Lifecycle

**Status: Approved requirements; M0 NexusCore, M1 NexusSkills, M2.1 NexusCombat, M2.2-1 NexusMobs core and M2.2-2 NexusMobs runtime lifecycles implemented (M2.2-2 pending review).**

NexusCore and every module JAR follow Paper's documented plugin lifecycle. Do not instantiate, force-enable or force-disable other Paper plugins.

## M0 NexusCore lifecycle
1. Paper loads NexusCore from `paper-plugin.yml` and calls `onEnable` on the server thread.
2. NexusCore captures server version and optional plugin states, creates services/events, registers `NexusApi` with Paper's `ServicesManager`, registers the `nexus.command.status` permission and registers `/nexus status` through Paper's Brigadier lifecycle API.
3. Module metadata loading, config loading/validation and SQLite initialization run asynchronously. `/nexus status` reports `loading`/`initializing` until they finish.
4. On a config or storage failure, NexusCore stays enabled in a degraded state and reports the failure in `/nexus status`. It never claims storage is ready when initialization failed.
5. On `onDisable`, NexusCore closes the event bus and service registry, closes the config executor with a bounded wait, closes SQLite with a bounded wait, removes the permission and unregisters the Paper service. Shutdown is synchronous with bounded waits, not fire-and-forget.
6. Paper owns plugin command cleanup on disable.

## M1 NexusSkills lifecycle
1. Paper loads NexusSkills from `paper-plugin.yml` after NexusCore (`load: BEFORE`, required, `join-classpath: true`) and calls `onEnable` on the server thread.
2. `onEnable` loads `NexusApi` from Paper's `ServicesManager`. If it is unavailable, NexusSkills logs an error and disables itself through Paper's plugin manager.
3. NexusSkills creates `SkillEngine` with `SkillLimits.defaults()`, `BukkitSkillScheduler`, `BukkitSkillEnvironment` and `ThreadLocalRandom`. `SkillsModule.start()` registers the engine as `SkillsApi` in the NexusCore service registry under `nexus:skills` and starts asynchronous initial loading of `plugins/NexusSkills/skills`.
4. Loading runs on the bounded `NexusSkills-Loader` worker. The initial result logs the loaded skill count or validation errors. A failed initial load leaves the catalog empty; a failed later reload keeps the previous catalog.
5. On `onDisable`, `SkillsModule.close()` closes the service registration first, then closes the engine: new invocations/reloads are rejected, active executions and pending delayed handles are cancelled, the loader executor closes with a bounded wait, the catalog and cooldowns are cleared, and registries are closed. Close is idempotent and logs `NexusSkills disabled.`.
6. M1 registers no commands, permissions, listeners or standalone scheduled tasks; all scheduled work belongs to engine executions and is cancelled on shutdown.

## M2.1 NexusCombat lifecycle
1. Paper loads NexusCombat from `paper-plugin.yml` after NexusCore (`load: BEFORE`, required, `join-classpath: true`) and calls `onEnable` on the server thread.
2. `onEnable` loads `NexusApi` from Paper's `ServicesManager`. If it is unavailable, NexusCombat logs an error and disables itself through Paper's plugin manager.
3. NexusCombat creates `PaperCombatTargetAdapter` (registers its `EntityDamageEvent` monitor listener), creates `CombatEngine` with `CombatLimits.defaults()` and calls `CombatModule.start()`. Start registers `CombatApi` under `nexus:combat` and begins asynchronous initial loading of `plugins/NexusCombat/profiles`. Start is idempotent; a registration or start failure closes partial state and disables the plugin.
4. Loading runs on the bounded `NexusCombat-Profiles` worker. Results log the loaded profile count or validation errors. A failed initial load keeps only `nexus:default`; a failed later reload keeps the previous snapshot.
5. Snapshots are immutable; for each `apply`, the adapter resolves the target on the global-region scheduler, runs damage on the target's entity scheduler and completes the pending future with a truthful `DamageResult`. Pending capacity exhaustion fails explicitly without queueing work.
6. On `onDisable`, `CombatModule.close()` closes the service registration first, then closes the engine: new calculations/applications/registrations fail, pending applications have handles cancelled and futures completed `FAILED` (`NexusCombat is disabled`), the adapter cancels active tasks and unregisters its listener, the profile executor closes with a bounded 1-second wait, and custom registries/profiles are cleared. Close is idempotent and logs `NexusCombat disabled.`.
7. M2.1 registers no commands, permissions, standalone scheduled tasks or database resources.

## M2.2-1 NexusMobs lifecycle
1. Paper loads NexusMobs from `paper-plugin.yml` after NexusCore (`load: BEFORE`, required, `join-classpath: true`) and calls `onEnable` on the server thread.
2. `onEnable` loads `NexusApi` from Paper's `ServicesManager`. If it is unavailable, NexusMobs logs an error and disables itself through Paper's plugin manager.
3. NexusMobs creates `MobEngine` with `MobLimits.defaults()` and calls `MobModule.start()`. Start registers `MobsApi` under `nexus:mobs` and begins asynchronous initial loading of `plugins/NexusMobs/mobs` on the bounded `NexusMobs-Loader` worker. Start is idempotent; a registration or start failure closes partial state and disables the plugin.
4. Loading parses and validates every `.yml` file on the worker and publishes one immutable catalog snapshot only when the whole candidate set is valid. The initial result logs the loaded definition count or validation errors. A failed initial load leaves the catalog empty; a failed later reload keeps the previous snapshot.
5. `onDisable` calls `MobModule.close()`, which closes the service registration first, then closes the engine: reloads fail with `NexusMobs is disabled`, the load executor closes with a bounded 1-second wait and the catalog is cleared. Close is idempotent and logs `NexusMobs disabled.`.
6. M2.2-1 registers no commands, permissions, listeners, scheduled tasks, PDC data or database resources; spawning and runtime entity lifecycle belong to M2.2-2.

## M2.2-2 NexusMobs lifecycle (Paper runtime adapter)
1. Paper loads NexusMobs from `paper-plugin.yml` with required NexusCore (`load: BEFORE`, `join-classpath: true`), optional NexusSkills (`load: BEFORE`, `required: false`) and optional NexusCombat (`load: AFTER`, `required: false`). NexusMobs loads when either optional plugin is absent.
2. `onEnable` loads `NexusApi` from Paper's `ServicesManager`; if unavailable it logs an error and disables itself. It creates `MobEngine`, `PaperMobPlatform`, `MobRuntimeService`, attaches the runtime to the engine, binds the platform listeners and calls `MobModule.start()`; any construction/start failure closes partially created state and disables the plugin.
3. The runtime registers lifecycle trigger names `MOB_SPAWN`, `MOB_DEATH`, `MOB_PHASE_TRANSITION` best-effort when `SkillsApi` is already in the NexusCore service registry, and re-checks before each dispatch. Initial mob definition loading remains asynchronous on the bounded `NexusMobs-Loader` worker; reloads are rejected while closing.
4. Spawn/despawn/cleanup work is scheduled through Paper's global-region, region and entity schedulers; spawn futures register a record only after entity initialization succeeds. Listeners are registered on the platform until disable.
5. On `onDisable`, `NexusMobsPlugin.closeQuietly` closes in order: module (`MobsApi` unregistered, reloads rejected, catalog cleared, loader closed with bounded wait), runtime (idempotent: pending spawn/despawn futures completed `FAILED` with `NexusMobs is disabled`, registry drained, owned and pending-despawn entities removed only when PDC identity matches, boss bars removed, skill/combat dispatchers closed), platform (all listeners unregistered via `HandlerList.unregisterAll`, tracked scheduler tasks cancelled, remaining boss bars removed). Close is idempotent and logs `NexusMobs disabled.`.
6. M2.2-2 registers no commands, permissions, database resources or persistent entity storage; the runtime registry is in-memory only and is not rebuilt from saved PDC entities at startup.

## Conceptual module states for later milestones
discovered → metadata validated → dependencies checked → initialized → enabled → active → disabling → disabled/failed. Exact implementation must respect Paper lifecycle.

Each module owns and cleans up its listeners, tasks, services, registry entries, commands, executors, caches and storage resources. Required dependency missing: dependent module does not enable. Optional integration missing: adapter stays disabled while Nexus continues. Invalid config: retain last-known-good snapshot. Storage outage: follow explicit degradation policy and never claim persistence succeeded.

Config reload is not plugin reload. Document restart-required changes; do not emulate unsafe full plugin reload behavior.
