# System Overview

**Status: Approved target design; M0 core foundation implemented.**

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

**Current repository state:** M0 NexusCore foundation is implemented. It includes the Gradle build, Paper-free API/common projects, Paper adapter library, NexusCore plugin lifecycle, minimal service registry and event bus, module metadata validation, strict config loading, SQLite schema v1, `/nexus status`, tests and CI workflow. Gameplay modules, gameplay APIs, MySQL, reload commands and compatibility adapters are not implemented yet. See `docs/development/DEVELOPMENT_LOG.md` for exact verification results and limitations.
