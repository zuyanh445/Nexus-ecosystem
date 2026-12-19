# Dependency Graph

**Status: Proposed dependency direction; M0 foundation and M1 NexusSkills implemented.**

## Implemented Gradle projects (M0/M1)
- `nexus-api` — public Paper-free contracts, including the M1 `io.github.zuyanh445.nexus.api.skills` contracts; no project dependencies.
- `nexus-common` — Paper-free utilities, version parsing, module metadata and safe YAML; depends on SnakeYAML Engine.
- `nexus-paper` — Paper adapter library; depends on Paper API as `compileOnly`.
- `nexus-core` — Paper plugin; depends on `nexus-api`, `nexus-common` and `nexus-paper`; bundles SQLite JDBC and SnakeYAML Engine in the shaded JAR. Paper API is `compileOnly`.
- `nexus-skills` — M1 gameplay plugin; compiles against `nexus-api` and Paper API as `compileOnly`; bundles SnakeYAML Engine relocated to `io.github.zuyanh445.nexus.skills.libs.snakeyaml.engine`. It has no Gradle dependency on `nexus-core`; at runtime it uses Paper's `join-classpath` dependency on NexusCore for the single `nexus-api` copy and registers `SkillsApi` in the NexusCore service registry.

Dependency direction: `nexus-api` ← `nexus-common`/`nexus-paper` ← `nexus-core`; `nexus-api` ← `nexus-skills` at compile time, with NexusCore supplying the runtime API classpath. There are no circular project dependencies. Future gameplay modules must not depend on `nexus-core`; they compile against `nexus-api` as `compileOnly` and use Paper's `join-classpath` dependency on NexusCore at runtime.

## Planned gameplay modules
- NexusCombat → Nexus API/Core.
- NexusMobs → Nexus API/Core; optional Skills and Combat contracts.
- NexusItems → Nexus API/Core; optional Skills and Combat contracts.

NexusSkills is implemented in M1; it provides the `SkillsApi` contract for later modules.

## Planned expansion
- NexusEnchant → Items contracts.
- NexusRPG → Combat/player profile contracts.
- NexusDungeons → Mobs, party and instance contracts.
- NexusQuest → player progression/events.
- NexusHUD → read-only state/events.
- NexusModels → model-provider abstraction and optional ModelEngine adapter.

Rules: no circular dependencies; justify compile-time dependencies; prefer public contracts/events; keep integrations optional; Nexus must not require MythicMobs/MMOItems. Conceptual arrows do not automatically imply Gradle project dependencies.
