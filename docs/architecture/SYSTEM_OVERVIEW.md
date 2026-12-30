# System Overview

**Status: Approved target design; M0 core foundation, M1 NexusSkills, M2.1 NexusCombat and M2.2-1 NexusMobs public API/Paper-free core implemented.**

Nexus Ecosystem is an independent modular Minecraft MMORPG plugin ecosystem intended to provide custom mobs, bosses, skills, combat, items and RPG progression without requiring MythicMobs or MMOItems at runtime.

## Goals
- Independently deployable module JARs with shared NexusCore contracts/services.
- Reusable skill engine shared by mobs, items, players and encounters.
- Hybrid storage: YAML/JSON authored definitions, SQLite/MySQL runtime data, Paper PDC metadata.
- Optional integrations and practical migration tools for existing server stacks.
- Safe reloads, versioned APIs, diagnostics and automated tests.

## Planned modules
NexusCore, NexusSkills, NexusCombat, NexusMobs, NexusItems, NexusEnchant, NexusRPG, NexusDungeons, NexusQuest, NexusHUD and NexusModels. Optional adapters may cover MythicMobs, MMOItems, MythicLib, PlaceholderAPI, Skript, WorldGuard and ModelEngine.

## Non-goals for first MVP
Reproducing every third-party feature; guaranteeing undocumented behavior; building a custom 3D renderer; executing arbitrary code from config; deploying directly to production.

“Full compatibility” means broad practical interoperability and migration coverage, not guaranteed perfect emulation. Support must be stated per plugin version and feature, with tests and diagnostics.

**Current repository state:** M0 NexusCore foundation, M1 NexusSkills, M2.1 NexusCombat and M2.2-1 NexusMobs public API/Paper-free core are implemented. NexusCore provides the Gradle build, Paper-free API/common projects, Paper adapter library, plugin lifecycle, minimal service registry and event bus, module metadata validation, strict config loading, SQLite schema v1, `/nexus status`, tests and CI workflow. NexusSkills is a separate deployable Paper plugin JAR with a Paper-free public skills API in `nexus-api`, strict YAML validation, immutable definitions, trigger/condition/target/action registries, bounded execution limits, delayed execution/cancellation and a minimal built-in action set. NexusCombat is a separate deployable Paper plugin JAR with Paper-free combat contracts in `nexus-api` (`CombatApi` under `nexus:combat`), a deterministic pure calculation engine, bounded modifier and damage type registries, strict versioned YAML profiles with atomic reload, an asynchronous Paper damage adapter and immutable observation events; `NEXUS_CUSTOM` mitigation is calculation-only and `apply()` rejects it. NexusMobs M2.2-1 is implemented as a separate deployable Paper plugin JAR with Paper-free mob contracts in `nexus-api` (`MobsApi` under `nexus:mobs`), a strict versioned YAML mob definition loader with whole-set atomic reload, a deterministic two-phase boss state machine and a bounded weighted drop-table roller; spawning, PDC identity and the Paper runtime adapter (M2.2-2), other gameplay modules, event-driven triggers, MySQL, reload commands and compatibility adapters are not implemented yet. See `docs/modules/NEXUS_SKILLS.md`, `docs/modules/NEXUS_COMBAT.md` and `docs/development/DEVELOPMENT_LOG.md` for exact behavior, verification results and limitations.
