# Nexus Ecosystem

Independent modular Minecraft MMORPG plugin ecosystem for Paper.

**Status:** M0 NexusCore foundation, M1 NexusSkills skill engine and M2a (M2.1) NexusCombat foundation implemented; NexusMobs (M2b/M2.2) and other gameplay modules are not implemented yet.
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

**Important:** Design documents describe the target architecture and implemented milestones. Do not claim a module, API, command or migration path exists until code and tests verify it. See [NexusSkills](docs/modules/NEXUS_SKILLS.md) for the implemented M1 skill engine and [NexusCombat](docs/modules/NEXUS_COMBAT.md) for the implemented M2a combat foundation (critical strikes, penetration, correlated Paper application; `NEXUS_CUSTOM` is calculation-only; NexusMobs remains Planned).
