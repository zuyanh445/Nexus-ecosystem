# Nexus Ecosystem

Independent modular Minecraft MMORPG plugin ecosystem for Paper.

**Status:** M0 NexusCore foundation, M1 NexusSkills skill engine, M2a (M2.1) NexusCombat foundation (accepted; PR #12 merged into `main` as `4098058`), M2.2-1 NexusMobs public API/Paper-free core and M2.2-2 NexusMobs Paper runtime adapter (implemented on `feature/m2-mobs-runtime`, pending review) are in place; other gameplay modules are not implemented yet.
**Architecture:** Separate module JARs with shared NexusCore.
**Storage:** YAML/JSON definitions, SQLite/MySQL runtime data, Paper PDC metadata. M0 uses SQLite only.
**Compatibility:** Broad interoperability and migration goal, verified per plugin version and feature. Perfect emulation is not assumed.

## Start here
1. Read [AGENTS.md](AGENTS.md) before code changes.
2. Read [documentation index](docs/README.md).
3. Read [system overview](docs/architecture/SYSTEM_OVERVIEW.md).
4. Read [architecture decision](docs/decisions/ADR-001-initial-architecture.md).
5. Follow [roadmap](docs/development/ROADMAP.md).

## Initial order
NexusCore → NexusSkills → NexusCombat → NexusMobs → NexusItems → compatibility/migration → expansion modules.

**Important:** Design documents describe the target architecture and implemented milestones. Do not claim a module, API, command or migration path exists until code and tests verify it. See [NexusSkills](docs/modules/NEXUS_SKILLS.md) for the implemented M1 skill engine and [NexusCombat](docs/modules/NEXUS_COMBAT.md) for the implemented M2a combat foundation (critical strikes, penetration, correlated Paper application; `NEXUS_CUSTOM` is calculation-only) and [NexusMobs](docs/modules/NEXUS_MOBS.md) for the implemented M2.2-1 public API, strict mob definition loader, boss state machine and drop-table roller plus the M2.2-2 Paper runtime adapter (spawning/despawning, PDC identity, runtime registry, boss bars, drop handling and optional NexusSkills/NexusCombat integration; pending independent review and owner acceptance).
