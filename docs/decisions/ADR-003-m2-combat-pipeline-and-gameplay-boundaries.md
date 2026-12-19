# ADR-003: M2 Combat Pipeline and Gameplay Module Boundaries

- **Status:** Proposed; requires project-owner review before runtime implementation.
- **Date:** 2026-12-19
- **Owner:** Project owner

## Context

M1 provides a bounded, reusable Skills API. M2 introduces shared combat behavior and custom mobs/bosses. If mob AI, skill actions and damage calculation each implement their own damage rules, Nexus will accumulate inconsistent mechanics and difficult migration paths.

Combat must also work independently of NexusMobs and NexusSkills. Public API contracts must remain Paper-free and gameplay modules must continue using NexusCore's shared API classloader.

## Proposed decisions

1. Implement NexusCombat as a separate deployable Paper plugin, with Paper-free contracts in nexus-api and service key nexus:combat.
2. Make damage calculation deterministic and pure. Applying damage is a separate asynchronous operation that uses the correct Paper scheduler.
3. Represent damage requests, sources, calculations and applied results as immutable values. Never expose or retain live Bukkit objects in public contracts.
4. Use explicit damage types and stable modifier ordering: ascending priority, then namespaced modifier ID; additive, multiplicative and mitigation stages are distinct.
5. Distinguish requested, calculated, event-adjusted and actually observed health damage. Never report a calculated value as actual damage dealt.
6. Ship Paper-delegated vanilla mitigation and a bypass-custom-mitigation mode first. Do not claim custom armor parity until the Paper application path has been verified against vanilla and third-party event behavior.
7. Make NexusMobs a separate plugin. It discovers NexusCombat and NexusSkills through NexusCore services; neither is a compile-time dependency of NexusMobs.
8. Use PDC as authoritative mob identity. Keep runtime entity references in bounded transient indexes and clean them on unload, death, removal and shutdown.
9. Keep definitions strict and versioned; reload is all-or-nothing and preserves last-known-good state.
10. Split M2 into M2.1 Combat foundation and M2.2 Mobs foundation. Mobs implementation must consume the public Combat contract, not Combat internals.

## Consequences

- Combat calculation can be unit-tested without Paper and reused by future items/RPG modules.
- Paper damage application remains a separate integration concern with explicit limitations.
- NexusMobs can still provide vanilla-backed mobs when optional Combat or Skills services are unavailable.
- M2 takes longer than implementing a mob plugin with embedded damage logic, but reduces coupling and rework.
- API names and exact Java signatures must be finalized during implementation without weakening the semantics above.

## Alternatives considered

- Put all combat logic inside NexusMobs: rejected because items, players and skills need shared combat rules.
- Make NexusMobs depend directly on NexusCombat and NexusSkills JARs at compile time: rejected to preserve optional integrations and avoid coupling.
- Treat the calculated damage as the applied damage: rejected because Paper events, armor, absorption, invulnerability and other plugins can change the actual result.
- Implement custom armor before verifying the Paper damage path: rejected due risk of double mitigation and misleading results.

## Acceptance before implementation

The project owner reviews and accepts or requests changes to this ADR. After acceptance, implement M2.1 first, verify it on the pinned Paper staging version, then implement M2.2 against the published public API.
