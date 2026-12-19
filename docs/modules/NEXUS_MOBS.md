# NexusMobs Specification

**Status: Planned; M2 implementation follows the NexusCombat public contract.**

NexusMobs provides custom mob and boss definitions, spawning, runtime identity, behavior orchestration, phases, equipment, drops and integration with NexusSkills and NexusCombat.

## Module and dependency boundaries

- Module ID: `nexus-mobs`; separate deployable Paper plugin JAR.
- Requires NexusCore; compiles against Paper and `nexus-api` only.
- Does not require NexusCombat or NexusSkills at plugin-load time. It discovers those services through NexusCore and disables only features that need a missing optional service.
- No compile-time dependency on NexusCombat, NexusSkills, MythicMobs or MMOItems.
- Public contracts: `io.github.zuyanh445.nexus.api.mobs`.
- Service key: `nexus:mobs`.

## Definitions

Definitions use namespaced IDs and strict versioned YAML. A definition contains:
- vanilla base entity type;
- display name and optional metadata;
- bounded base attributes;
- equipment references and drop table references;
- spawn constraints and per-world/global caps;
- optional combat profile ID;
- optional skill IDs for lifecycle/phase actions;
- optional boss configuration.

Unknown fields, invalid entity types, malformed IDs and out-of-range values reject the candidate definition set. Reload is all-or-nothing and preserves last-known-good definitions.

## Runtime identity and lifecycle

- PDC is authoritative for Nexus mob ID, definition ID, runtime instance ID and schema version.
- Display name, lore and scoreboard tags are not authoritative identity.
- Runtime index is rebuilt/validated against loaded entities; stale references are pruned.
- Track spawn, chunk unload/load, death, despawn, entity removal and plugin shutdown.
- Do not persist Bukkit entity objects. Persist UUIDs and immutable snapshots only.
- Cleanup must not remove unrelated vanilla entities or entities owned by other plugins.

## Spawn and caps

- Validate world, location, chunk state, entity type and permission/region policy before spawning.
- Enforce global, per-world and per-definition caps before entity creation.
- Bound batch spawn count and reject overload.
- Use correct Paper scheduler for entity/world work.
- Do not force-load chunks as a side effect of lookup or cleanup.

## Boss state machine

Boss phases are explicit states with:
- stable phase ID and priority/order;
- entry condition;
- optional exit condition;
- entry/active/exit skill references;
- bounded transition count and cooldown/debounce.

Transitions are evaluated from snapshots and applied on the entity scheduler. A phase transition must not recursively re-enter itself in the same tick. Invalid or missing skill references are reported during validation when NexusSkills is present; runtime absence is handled as a disabled optional feature.

Boss bars are owned by NexusMobs and cleaned up on death, unload policy, removal and disable. Audience membership is bounded and refreshed without unbounded per-player tasks.

## NexusCombat integration

When NexusCombat is present, NexusMobs may assign a combat profile and submit explicit `DamageRequest` objects for mob-specific attacks. It must not manually duplicate armor/resistance calculation. If NexusCombat is absent, base vanilla mob behavior remains available; custom combat features are disabled with a clear diagnostic.

## NexusSkills integration

When NexusSkills is present, NexusMobs may invoke loaded skills for spawn, phase entry/exit, timed abilities and death. Invocation remains asynchronous; callbacks must not block server threads and any Paper follow-up work must be scheduled correctly. Mobs must not assume that a skill invocation succeeded until its result completes.

## Drops

- Drop tables use bounded weighted entries and validated item references.
- Validate finite non-negative weights and total weight bounds.
- Resolve item providers through public service contracts; do not inspect another module's internals.
- If NexusItems is absent, only supported vanilla item drops are available.
- Random selection must be injectable for deterministic tests.

## M2 MVP and exit criteria

1. Load and validate a small set of custom mob definitions.
2. Spawn a configured vanilla-backed custom mob and attach PDC identity.
3. Apply bounded attributes and equipment.
4. Track death/removal/unload and clean runtime indexes.
5. Invoke one NexusSkills ability through the public service.
6. Assign a NexusCombat profile and exercise the public combat service when available.
7. Implement a two-phase boss state machine with a bounded transition test.
8. Generate a bounded vanilla drop table.
9. Verify clean plugin enable/disable and staging on the pinned Paper version.

MythicMobs import and advanced AI are not part of the first M2 implementation.