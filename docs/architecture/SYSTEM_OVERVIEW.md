# System Overview

**Status: Approved target design. Implementation pending.**

Nexus Ecosystem is an independent, modular Minecraft MMORPG plugin ecosystem intended to provide custom mobs, bosses, skills, combat, items and RPG progression without requiring MythicMobs/MMOItems at runtime.

## Goals
- Separate deployable JARs with shared NexusCore contracts/services.
- Reusable skill engine shared by mobs, items, players and encounters.
- Hybrid storage: YAML/JSON authored definitions, SQL runtime data, Paper PDC metadata.
- Optional integrations and practical migration tools for existing server stacks.
- Safe reloads, versioned APIs, diagnostics and automated tests.

## Planned modules
NexusCore, NexusSkills, NexusCombat, NexusMobs, NexusItems, NexusEnchant, NexusRPG, NexusDungeons, NexusQuest, NexusHUD and NexusModels. Optional adapters may cover MythicMobs, MMOItems, MythicLib, PlaceholderAPI, Skript, WorldGuard and ModelEngine.

## Non-goals for the first MVP
Reproducing every third-party feature; guaranteeing undocumented behavior; building a custom 3D renderer; executing arbitrary code from config; deploying directly to production.

## Compatibility meaning
The goal is broad practical interoperability and migration coverage, not a guarantee of perfect emulation. Support must be stated per plugin version and feature, with tests and diagnostics.

## Current repository state
Documentation baseline only. Do not claim any plugin module, API, command or migration path is implemented until code and tests demonstrate it.
