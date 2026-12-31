# Architecture

**Status: Approved target design; M0 foundation, M1 NexusSkills, M2.1 NexusCombat, M2.2-1 NexusMobs public API/Paper-free core and M2.2-2 NexusMobs Paper runtime adapter implemented (M2.2-2 pending review).**

## Layers
1. nexus-api: public interfaces and shared domain contracts.
2. nexus-common: shared utilities/value types where Paper-independent.
3. nexus-paper: Paper-specific adapters.
4. nexus-core: plugin entry point, module coordination, registries, config, storage abstractions, events and diagnostics.
5. Gameplay modules: mobs, skills, combat, items and later RPG features.
6. Integration adapters: optional third-party connections.

Each deployable module is a separate JAR and follows Paper's normal plugin lifecycle. NexusCore is a required dependency for Nexus gameplay modules. Do not build a custom loader that bypasses Paper or force-enables/disables plugins.

M0 implements the four foundation Gradle projects; `nexus-core` is the deployable core plugin JAR and `nexus-paper` is a library. M1 adds the fifth Gradle project, `nexus-skills`, as a separate deployable Paper plugin JAR with Paper-free public contracts in `nexus-api` and Paper adapters inside `nexus-skills`. M2.1 adds `nexus-combat` as a separate deployable Paper plugin JAR with Paper-free combat contracts in `nexus-api` and Paper adapters inside `nexus-combat`; `NEXUS_CUSTOM` mitigation is calculation-only and `apply()` rejects it. The exact Paper plugin dependency and classloading contract is in [PACKAGING_AND_CLASSLOADING.md](PACKAGING_AND_CLASSLOADING.md). M2.2-1 adds `nexus-mobs` as a separate deployable Paper plugin JAR with Paper-free mob contracts in `nexus-api` (`MobsApi` under `nexus:mobs`), a strict YAML definition loader with atomic reload, a Paper-free two-phase boss state machine and a weighted drop-table roller. M2.2-2 adds its Paper runtime adapter on `feature/m2-mobs-runtime`: a Paper-free runtime coordinator (`MobRuntimeService`, registry, limits, lifecycle, skill/combat dispatchers) plus a thin `PaperMobPlatform` adapter (scheduler-context spawn/despawn, PDC identity, attributes/equipment/display, death/removal listeners, one drop-table roll per death, boss phase bars, optional NexusSkills/NexusCombat service bridges); see [NEXUS_MOBS.md](../modules/NEXUS_MOBS.md). Other gameplay modules are planned for later milestones.

Modules declare stable IDs, versions, compatible Nexus API ranges and required/optional dependencies. Use public service interfaces and typed events. Avoid circular dependencies and private implementation access.

Database/blocking file I/O runs asynchronously. World/entity operations use the correct Paper server/entity scheduler for the chosen Paper version. Pass immutable snapshots across threads where practical.

Reload parses and validates candidate configuration first, then publishes it. On failure retain last-known-good state. Config reload is not plugin reload; report restart-required changes.

Skill execution is declarative and bounded. Never evaluate arbitrary code from YAML. Limit recursion, chain depth, action/target counts, delayed tasks and execution time. M1 implements this in NexusSkills: strict YAML parsing into typed actions/conditions/selectors, Paper-free execution abstractions with Paper adapters, server-thread scheduling, pending delayed task tracking, chain path recursion checks and cancellation on explicit request or module shutdown. See [NEXUS_SKILLS.md](../modules/NEXUS_SKILLS.md).

Combat calculation is pure, deterministic and Paper-free; damage application is asynchronous through Paper's schedulers and reports calculated, event-adjusted and measured health outcomes separately. M2.1 implements this in NexusCombat with strict versioned YAML profiles, atomic reload, bounded registries/queues/executors and immutable observation events. See [NEXUS_COMBAT.md](../modules/NEXUS_COMBAT.md).

Use semantic versioning. Breaking changes may occur during 0.x but must be documented. Stable 1.x public API breaks require a major version and migration guide.
