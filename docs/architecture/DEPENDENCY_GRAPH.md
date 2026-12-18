# Dependency Graph

**Status: Proposed dependency direction; M0 foundation projects implemented.**

## M0 Gradle projects
- `nexus-api` — public Paper-free contracts; no project dependencies.
- `nexus-common` — Paper-free utilities, version parsing, module metadata and safe YAML; depends on SnakeYAML Engine.
- `nexus-paper` — Paper adapter library; depends on Paper API as `compileOnly`.
- `nexus-core` — Paper plugin; depends on `nexus-api`, `nexus-common` and `nexus-paper`; bundles SQLite JDBC and SnakeYAML Engine in the shaded JAR. Paper API is `compileOnly`.

Dependency direction: `nexus-api` ← `nexus-common`/`nexus-paper` ← `nexus-core`. There are no circular project dependencies. Future gameplay modules must not depend on `nexus-core`; they compile against `nexus-api` as `compileOnly` and use Paper's `join-classpath` dependency on NexusCore at runtime.

## Planned gameplay modules
- NexusSkills → Nexus API/Core.
- NexusCombat → Nexus API/Core.
- NexusMobs → Nexus API/Core; optional Skills and Combat contracts.
- NexusItems → Nexus API/Core; optional Skills and Combat contracts.

## Planned expansion
- NexusEnchant → Items contracts.
- NexusRPG → Combat/player profile contracts.
- NexusDungeons → Mobs, party and instance contracts.
- NexusQuest → player progression/events.
- NexusHUD → read-only state/events.
- NexusModels → model-provider abstraction and optional ModelEngine adapter.

Rules: no circular dependencies; justify compile-time dependencies; prefer public contracts/events; keep integrations optional; Nexus must not require MythicMobs/MMOItems. Conceptual arrows do not automatically imply Gradle project dependencies.
