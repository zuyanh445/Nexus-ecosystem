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

## M2.1 implementation notes and adjustments (2026-12-20)

**Status remains Proposed.** The M2.1 implementation task was explicitly authorized, but this ADR was not silently marked accepted. The project owner still needs to review the decisions below and either accept this ADR or request changes before M2.2.

**Document discrepancy:** a separate document, `docs/decisions/ADR-003-m2-combat-mobs-foundation.md` (added to `main` by PR #6), states `Status: Accepted for M2 implementation`. That document and this pipeline ADR share the ADR-003 number and differ on status and detail. This pipeline ADR remains Proposed; the discrepancy is recorded here and should be resolved by the project owner (rename/merge one document and confirm the accepted content).

Unresolved decisions identified before implementation and how M2.1 handled them:

- **Critical strikes and penetration:** the older foundation ADR lists critical strike and penetration stages, but this pipeline ADR does not require them and no request/profile schema was approved for them. M2.1 does not implement critical strikes, penetration or lower bounds. Pipeline order is validate -> additive -> multiplicative -> mitigation -> caps.
- **Mutable/cancellable events:** NexusCore `EventBus` supports synchronous observation but this ADR requires immutable observation without internal state mutation. M2.1 uses immutable `DamageCalculationEvent` and `DamageAppliedEvent` only. Cancellation stays in Paper's `EntityDamageEvent` layer; there are no cancellable Nexus combat events. Event thread behavior is documented in `NEXUS_COMBAT.md`.
- **`NEXUS_CUSTOM` application:** no Paper path avoiding duplicate vanilla mitigation has been verified. M2.1 implements `NEXUS_CUSTOM` as calculation-only (mitigation modifiers, flat armor subtraction, then resistance fraction) and rejects `apply()` with `INVALID`. A custom application strategy remains an open decision.
- **Modifier scopes:** M2.1 defines explicit `GLOBAL`, `SOURCE`, `TARGET` and `DAMAGE_TYPE` scopes. `SOURCE` matches either source actor UUID or source entity UUID; ambiguous or duplicate registrations are rejected. `MODIFIER` evaluation runs without engine locks and recursion is blocked per engine thread-local.
- **Modifier arithmetic:** additive = flat damage in `[-1_000_000, 1_000_000]`; multiplicative = percent change in `[-100, 100]` with factor `1 + value / 100` combined multiplicatively; mitigation = fraction `[0, 1]` with factor `1 - value` combined multiplicatively. Every stage clamps to `[0, 1_000_000]`; caps use the smallest of profile `max-damage` and per-type cap and apply to `TRUE` too. Order is ascending priority, then operation class `ADDITIVE < MULTIPLICATIVE < MITIGATION`, then namespaced ID.
- **Resistance and armor representation:** armor is a flat damage-point subtraction in `[0, 1_000_000]`; resistance is a fraction `[0, 1]` reducing damage by that fraction. `TRUE` damage cannot have a resistance entry and bypasses all Nexus mitigation, while still honoring caps and Paper cancellation/target safety.
- **Paper damage source and event observation:** M2.1 applies damage through `Damageable#damage(amount, DamageSource.builder(org.bukkit.damage.DamageType.GENERIC).build())` and observes `EntityDamageEvent` at `MONITOR` priority via a thread-local capture during the synchronous damage call. `eventAdjustedAmount` is observed `getFinalDamage()`; `observedHealthDelta` is measured before/after health. Nested same-entity damage during the call can misattribute the captured event; this is documented as a limitation.
- **Profile schema and limits:** `schema-version: 1` profiles use required `id` and optional `armor`, `resistances`, `limits` (`max-damage`, `type-caps`). `nexus:default` is built-in and reserved. Unknown fields, duplicate keys, non-string keys, tags, non-finite/out-of-range values, unsupported types and TRUE resistances are rejected. Limits: 256 modifiers, 64 types, 64 profiles, 128 pending applications, 64 profile files, 65,536 bytes and code points per file, 20 collection aliases, 16 queued profile tasks, 32 context entries, 32 reported errors.
- **Lifecycle:** `CombatApi` registers under `nexus:combat`; reload parses off-thread on one bounded worker, publishes atomically and keeps last-known-good on failure. Service removal, pending-future failure, task cancellation, listener unregistration and bounded executor shutdown occur on disable.

Verification recorded for M2.1: full clean build passed with 183 tests (71 `nexus-combat`); JAR inspection is clean; disposable Paper 26.3-277 staging passed 22 probe checks with `failures=0`, service removal after disable, clean shutdown and no errors. Exact commands, results and limitations are in `docs/modules/NEXUS_COMBAT.md` and `docs/development/DEVELOPMENT_LOG.md`. NexusMobs remains Planned.
