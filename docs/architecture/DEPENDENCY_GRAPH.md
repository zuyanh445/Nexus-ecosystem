# Dependency Graph

**Status: Implemented Gradle projects (M0, M1, M2.1, M2.2-1, M2.2-2); M2.2-2 NexusMobs Paper runtime adapter is implemented on `feature/m2-mobs-runtime` and pending review.**

## Implemented Gradle projects (M0, M1, M2.1, M2.2-1, M2.2-2)
- `nexus-api` — public Paper-free contracts, including M1 skills contracts; no project dependencies.
- `nexus-common` — Paper-free utilities, version parsing, module metadata and safe YAML; depends on SnakeYAML Engine.
- `nexus-paper` — Paper adapter library; depends on Paper API as `compileOnly`.
- `nexus-core` — Paper plugin; depends on `nexus-api`, `nexus-common` and `nexus-paper`; bundles SQLite JDBC and SnakeYAML Engine in the shaded JAR. Paper API is `compileOnly`.
- `nexus-skills` — M1 gameplay plugin; compiles against `nexus-api` and Paper API as `compileOnly`; bundles relocated SnakeYAML Engine. It has no Gradle dependency on `nexus-core`; at runtime it uses Paper's `join-classpath` dependency on NexusCore for the single `nexus-api` copy and registers `SkillsApi` in the NexusCore service registry.
- `nexus-combat` — M2.1 combat plugin (Implemented, 2026-12-20); compiles against `nexus-api` and Paper API as `compileOnly`; bundles SnakeYAML Engine relocated to `io.github.zuyanh445.nexus.combat.libs.snakeyaml.engine`; no Gradle dependency on `nexus-core`, `nexus-skills` or NexusMobs. At runtime it uses Paper's `join-classpath` dependency on NexusCore for the single `nexus-api` copy and registers `CombatApi` under `nexus:combat`. It works without MythicMobs/MMOItems or other gameplay modules.

## M2 module boundaries
- `nexus-combat` — separate Paper plugin (Implemented M2.1); compiles against `nexus-api` and Paper API as `compileOnly`; registers `CombatApi` at `nexus:combat`. No compile-time dependency on NexusMobs or NexusSkills.
- `nexus-mobs` — M2.2-1 Paper-free core plus M2.2-2 Paper runtime adapter (Implemented 2026-12-29 / 2026-12-31; M2.2-2 pending review); compiles against `nexus-api` and Paper API as `compileOnly`; bundles relocated SnakeYAML Engine under `io.github.zuyanh445.nexus.mobs.libs.snakeyaml.engine`; no Gradle dependency on `nexus-core`, `nexus-combat`, `nexus-skills` or `nexus-items`. It registers `MobsApi` at `nexus:mobs`, loads and validates strict v1 mob definitions with atomic reload, contains the Paper-free boss state machine and drop-table roller, and adds the runtime coordinator plus `PaperMobPlatform` adapter for spawning/despawning, PDC identity and runtime registry, attributes/equipment/display initialization, death/external-removal cleanup, one drop roll per death, boss phases/boss bars and optional public-contract NexusSkills/NexusCombat integration. `paper-plugin.yml` declares NexusCore required (`load: BEFORE`, `join-classpath: true`), NexusSkills optional (`load: BEFORE`), and NexusCombat optional (`load: AFTER`); `nexus-module.yml` lists optional `nexus-skills` and `nexus-combat`.
- All gameplay modules use Paper's `join-classpath` dependency on NexusCore to share one API classloader. They must not bundle `nexus-api` classes.
- NexusCombat and NexusMobs must not access each other's internals. Mobs uses only the public CombatApi contract when present.
- Skills integration from NexusMobs uses the existing public SkillsApi contract; no Gradle project dependency is required. Optional integrations are resolved at runtime through the NexusCore service registry (`SkillsApi.SERVICE_KEY`, `CombatApi.SERVICE_KEY`) and remain no-ops when the service is absent.

## Dependency direction
`nexus-api` ← `nexus-common` / `nexus-paper` ← `nexus-core`; `nexus-api` ← each gameplay module at compile time, with NexusCore supplying the runtime API classpath. No circular project dependencies.

## Planned expansion
- NexusItems → Nexus API/Core; optional Skills and Combat contracts.
- NexusEnchant → Items contracts.
- NexusRPG → Combat/player profile contracts.
- NexusDungeons → Mobs, party and instance contracts.
- NexusQuest → player progression/events.
- NexusHUD → read-only state/events.
- NexusModels → model-provider abstraction and optional ModelEngine adapter.

Rules: no circular dependencies; justify compile-time dependencies; prefer public contracts/events; keep integrations optional; Nexus must not require MythicMobs/MMOItems. Conceptual arrows do not automatically imply Gradle project dependencies.