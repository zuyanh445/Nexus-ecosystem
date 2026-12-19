# Dependency Graph

**Status: Implemented Gradle projects (M0/M1); M2 module boundaries approved for implementation.**

## Implemented Gradle projects (M0/M1)
- `nexus-api` — public Paper-free contracts, including M1 skills contracts; no project dependencies.
- `nexus-common` — Paper-free utilities, version parsing, module metadata and safe YAML; depends on SnakeYAML Engine.
- `nexus-paper` — Paper adapter library; depends on Paper API as `compileOnly`.
- `nexus-core` — Paper plugin; depends on `nexus-api`, `nexus-common` and `nexus-paper`; bundles SQLite JDBC and SnakeYAML Engine in the shaded JAR. Paper API is `compileOnly`.
- `nexus-skills` — M1 gameplay plugin; compiles against `nexus-api` and Paper API as `compileOnly`; bundles relocated SnakeYAML Engine. It has no Gradle dependency on `nexus-core`; at runtime it uses Paper's `join-classpath` dependency on NexusCore for the single `nexus-api` copy and registers `SkillsApi` in the NexusCore service registry.

## M2 module boundaries
- `nexus-combat` — separate Paper plugin; compiles against `nexus-api` and Paper API as `compileOnly`; registers `CombatApi` at `nexus:combat`. No compile-time dependency on NexusMobs or NexusSkills.
- `nexus-mobs` — separate Paper plugin; compiles against `nexus-api` and Paper API as `compileOnly`; registers `MobsApi` at `nexus:mobs`. Discovers NexusCombat and NexusSkills as optional services through NexusCore. It does not compile against their implementations.
- All gameplay modules use Paper's `join-classpath` dependency on NexusCore to share one API classloader. They must not bundle `nexus-api` classes.
- NexusCombat and NexusMobs must not access each other's internals. Mobs uses only the public CombatApi contract when present.
- Skills integration from NexusMobs uses the existing public SkillsApi contract; no Gradle project dependency is required.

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