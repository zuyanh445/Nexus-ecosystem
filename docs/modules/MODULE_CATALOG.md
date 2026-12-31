# Module Catalog

**Status: M0 foundation, M1 NexusSkills, M2a (M2.1) NexusCombat foundation (accepted; PR #12 merged as `4098058`), M2.2-1 NexusMobs public API/Paper-free core and M2.2-2 NexusMobs Paper runtime adapter implemented (M2.2-2 on `feature/m2-mobs-runtime`, pending review); other gameplay modules Planned.**

| Module | Responsibility | Priority | Status |
|---|---|---|---|
| NexusCore | Lifecycle, services, events, config, storage, registries, diagnostics | P0 | M0 foundation implemented |
| NexusSkills | Triggers, conditions, targets, actions, cooldowns | P0 | M1 foundation implemented |
| NexusCombat | Damage pipeline, damage types, mitigation, critical strikes, penetration, Paper application | P1 | M2a (M2.1) foundation implemented |
| NexusMobs | Custom mobs, bosses, phases, spawn, AI, drops | P1 | M2.2-1 public API/Paper-free core and M2.2-2 Paper runtime adapter (spawning, PDC identity, boss bars, optional Skills/Combat integration) implemented; M2.2-2 pending review |
| NexusItems | Items, stats, rarity, abilities, crafting, upgrades | P2 | Planned |
| NexusEnchant | Custom enchantments | P3 | Planned |
| NexusRPG | Classes, levels, EXP, attributes, progression | P3 | Planned |
| NexusDungeons | Instances, parties, waves, encounters, rewards | P3 | Planned |
| NexusQuest | Quests, progress, achievements | P3 | Planned |
| NexusHUD | Boss bars and player status UI | P3 | Planned |
| NexusModels | Model-provider and animation integrations | P3 | Planned |

Potential optional adapters: nexus-mythicmobs, nexus-mmoitems, nexus-mythiclib, nexus-placeholderapi, nexus-skript, nexus-worldguard, nexus-modelengine.

## ID grammar (finalized for M0)
- Module IDs match `[a-z][a-z0-9-]{0,63}`.
- Service key namespace and key parts match `[a-z][a-z0-9-]{0,63}` and are written as `namespace:key`.
- Module metadata uses `nexus-module.yml` schema version 1. See `docs/modules/NEXUS_CORE.md` and ADR-002.
