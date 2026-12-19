# NexusCombat Specification

**Status: M2 design baseline approved for implementation; no runtime code is implemented yet.**

NexusCombat is the shared damage and combat calculation service for Nexus gameplay modules. It must run without MythicMobs, MMOItems or NexusMobs. Its public contracts are Paper-free and live in `nexus-api`; the deployable implementation is a separate `nexus-combat` Paper plugin.

## Goals

- One deterministic damage pipeline for mobs, skills, items and RPG progression.
- Explicit damage types, source attribution, modifier ordering and mitigation rules.
- Distinguish requested damage, calculated damage, event-adjusted damage and health actually lost.
- Safe extension points for other modules without exposing engine internals.
- Preserve vanilla server behavior where configured; do not silently apply vanilla armor and custom armor twice.
- Make calculations independently testable without a running Paper server.

Non-goals for M2 MVP: full MMO stat sheets, player class progression, item stat parsing, complex elemental reactions, threat/aggro, combat log UI and compatibility emulation.

## Module and dependency boundaries

- Module ID: `nexus-combat`; separate deployable JAR.
- Requires NexusCore and its public API classpath using Paper `join-classpath`.
- Does not require NexusMobs, NexusSkills, MythicMobs or MMOItems.
- NexusMobs and NexusItems may discover `CombatApi` through the NexusCore service registry. They must treat it as optional unless a feature explicitly requires it.
- No compile-time dependency from NexusCombat to NexusMobs or NexusSkills.
- Public API package: `io.github.zuyanh445.nexus.api.combat`.
- Service key: `nexus:combat`.

## Domain model

### Damage types

MVP built-ins:
- `PHYSICAL`
- `FIRE`
- `ICE`
- `LIGHTNING`
- `POISON`
- `ARCANE`
- `TRUE`

Type identifiers are stable uppercase namespaced keys. Unknown custom types are rejected at request validation unless registered. `TRUE` bypasses configured armor/resistance mitigation, but never bypasses explicit cancellation, target invulnerability, world protection or server safety checks.

### Damage request

An immutable `DamageRequest` contains:
- unique request ID;
- source attribution (optional actor UUID, optional source entity UUID, optional module/key);
- target UUID;
- damage type;
- non-negative finite base amount;
- immutable scalar context values;
- flags describing whether vanilla mitigation is delegated to Paper or custom mitigation is authoritative.

Reject NaN, infinity, negative amounts, invalid identifiers and oversized context maps. Never retain live Bukkit objects in public API objects.

### Calculation result

An immutable `DamageCalculation` reports:
- requested base amount;
- amount after additive modifiers;
- amount after multiplicative modifiers;
- amount after mitigation;
- final calculated amount;
- ordered modifier trace and rejection/validation details.

Calculation is pure: same request, profile snapshot and registered modifier snapshot must produce the same result. It must not access Bukkit, mutate entities or schedule tasks.

### Applied result

An immutable `DamageResult` distinguishes:
- `APPLIED`
- `CANCELLED`
- `INVALID`
- `TARGET_UNAVAILABLE`
- `FAILED`

It includes the calculation, event-adjusted amount when known, actual health delta when measurable, and a concise reason. Do not report calculated damage as actual health lost. Absorption, invulnerability frames, armor, external listeners and other plugins can change the final outcome.

## Pipeline

1. Validate request and resolve immutable combat profile snapshots.
2. Run pre-calculation hooks/modifiers in deterministic order.
3. Apply additive modifiers.
4. Apply multiplicative modifiers.
5. Apply configured armor and resistance mitigation.
6. Clamp to configured global and per-type bounds.
7. Publish a calculation result for observation/debugging.
8. If applying damage, dispatch through the Paper adapter on the correct entity/server scheduler.
9. Respect Paper's damage event and other plugins' cancellation/modification.
10. Report applied amount and health delta only when the adapter can observe them reliably.

Modifier ordering:
- Sort by ascending integer priority, then stable namespaced modifier ID.
- Within a priority group, additive modifiers run before multiplicative modifiers, then mitigation modifiers.
- A modifier may only mutate the calculation builder supplied to it; it cannot directly mutate entities or recursively submit damage.
- Duplicate modifier IDs are rejected. Exceptions fail the request closed and are logged with request ID.
- Modifier output must be finite and bounded. Invalid output rejects the calculation rather than propagating NaN/infinity.

The implementation must define whether a modifier is source-side, target-side or global. A modifier cannot be registered with an ambiguous scope.

## Vanilla mitigation policy

Avoid accidental double mitigation. Each request declares one of:
- `PAPER_VANILLA`: Nexus calculates Nexus-specific modifiers and delegates the resulting amount to Paper's normal damage path. Vanilla armor, potion effects and other server mechanics may still change the applied result.
- `NEXUS_CUSTOM`: Nexus calculates configured Nexus armor/resistance and uses a documented Paper application strategy that avoids applying the same vanilla mitigation twice. If that cannot be guaranteed for a damage source, reject the mode or explicitly mark the limitation.
- `BYPASS_CUSTOM_MITIGATION`: skip Nexus armor/resistance. This does not mean bypassing Paper cancellation, invulnerability or protection listeners.

The M2 MVP must ship `PAPER_VANILLA` and `BYPASS_CUSTOM_MITIGATION` first. Do not claim complete custom armor parity until staging tests prove the application path.

## API shape (design contract, not implemented yet)

Expected service:
- `CombatApi.calculate(DamageRequest)`: pure calculation result; safe from any thread.
- `CombatApi.apply(DamageRequest)`: asynchronous `CompletableFuture<DamageResult>`; entity lookup and Paper damage application occur on the correct scheduler.
- `CombatApi.damageTypes()`: immutable snapshot of registered damage types.
- `CombatApi.modifiers()`: controlled registration handles for custom modifiers.
- `CombatApi.profiles()`: immutable snapshot/lookup of target combat profiles.

API names and exact signatures may be refined during implementation, but thread safety, result semantics and the no-live-Bukkit-types rule are binding.

## Configuration

Definitions are authored as YAML and parsed strictly into immutable models. Unknown fields, duplicate keys, invalid ranges and unknown required types fail validation. Reload is all-or-nothing and preserves last-known-good state.

MVP profile fields:
- schema version;
- profile ID;
- armor value;
- per-damage-type resistance values;
- optional damage caps.

All values must have explicit finite bounds. No arbitrary expression evaluation, scripts, reflection or executable snippets in YAML.

## Safety and performance

- All calculation inputs are immutable snapshots.
- Bound modifier count, profile count, context entries and request size.
- Bound pending apply operations and reject overload explicitly.
- Never block the Paper main/entity thread on futures or database I/O.
- Never call `Thread.sleep` on a server thread.
- Entity/world mutation must use the correct Paper scheduler for the selected Paper version.
- Do not hold engine locks while invoking external modifiers or Paper events.
- Prevent recursive damage submission from a modifier; nested damage must be explicit and separately budgeted if introduced later.
- Close all registration handles, listeners, tasks and executors during plugin disable.

## Tests and M2 exit criteria

Pure unit tests:
- request validation, finite/range checks and immutable snapshots;
- stable ordering for same/different priorities;
- additive, multiplicative and mitigation arithmetic;
- caps, resistance boundaries and TRUE damage semantics;
- deterministic calculation and modifier failure handling;
- duplicate registration and close/unregister behavior;
- concurrent calculation and reload snapshots.

Paper adapter/staging tests:
- service registration and cleanup;
- target missing/unavailable;
- Paper event cancellation and modification;
- correct thread/scheduler behavior;
- distinguish calculated amount from observed health delta;
- no duplicate vanilla/custom mitigation for supported modes.

A NexusCombat JAR is not considered complete until CI passes, it loads with NexusCore on a disposable Paper 26.3 staging server, and the documented application semantics are verified.