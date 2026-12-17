# NexusItems Specification

**Status: Planned.**

Purpose: custom item definitions, stable identity, stats, rarity, abilities, crafting and upgrades.

Planned capabilities: namespaced item IDs and definition versions; display/material/lore/model metadata; rarity/stats; attribute modifiers; NexusSkills abilities; sets, upgrades, crafting and loot.

Store authoritative identity in PDC, not lore/display name. Define copy, stacking, serialization, migration and unknown-definition behavior.

MMOItems migration must preserve source configs, map supported fields and report partial/unsupported mechanics. Never silently drop data.

MVP: register item definition, create PDC-identified item, reconstruct after restart, apply a tested stat modifier, invoke a skill and detect unknown/outdated definitions.
