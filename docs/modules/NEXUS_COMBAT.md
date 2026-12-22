# NexusCombat Specification

**Status: Implemented (M2a NexusCombat foundation, 2026-12-22; initial M2.1 foundation 2026-12-20). NexusMobs remains Planned.**

NexusCombat is the shared damage calculation and Paper damage application service for Nexus gameplay modules. It runs without MythicMobs, MMOItems, NexusMobs or NexusSkills. Public contracts are Paper-free and live in `nexus-api`; the deployable implementation is the separate `nexus-combat` Paper plugin JAR.

- Module ID: `nexus-combat`
- Version: `0.1.0-SNAPSHOT` (M2a; M2.1 baseline)
- Public API: `io.github.zuyanh445.nexus.api.combat` in `nexus-api`; API version `0.1.0`
- Implementation package: `io.github.zuyanh445.nexus.combat`
- Service key: `CombatApi.SERVICE_KEY` = `nexus:combat`
- Module metadata: `nexus-api: '>=0.1.0 <0.2.0'`, requires `nexus-core`
- Paper dependency: `NexusCore` with `load: BEFORE`, `required: true`, `join-classpath: true`
- Data directory: `plugins/NexusCombat/`; profiles are loaded from `plugins/NexusCombat/profiles/*.yml`

**ADR authority:** [ADR-003-m2-combat-mobs-foundation.md](../decisions/ADR-003-m2-combat-mobs-foundation.md) is the accepted ADR for M2 (`Status: Accepted for M2 implementation`) and is authoritative and unchanged. The former `ADR-003-m2-combat-pipeline-and-gameplay-boundaries.md` draft was renamed and reframed as non-authoritative [M2-COMBAT-PIPELINE-IMPLEMENTATION-NOTES.md](../decisions/M2-COMBAT-PIPELINE-IMPLEMENTATION-NOTES.md); it is not a competing architectural decision, and M2a implements the accepted criteria without weakening them. NexusMobs is not implemented.

## Public API (`nexus-api`)

All public values are immutable Java records/enums/contracts with no Bukkit, Paper, World, Location or live entity references.

| Type | Purpose |
|---|---|
| `CombatApi` | Service contract: `calculate`, `apply`, `damageTypes`, `profiles`, `profile`, `registerDamageType`, `registerModifier`, `reloadProfiles` |
| `DamageRequest` | Request ID, optional source actor/entity UUID, optional namespaced source module, target UUID, `DamageType`, base amount, profile ID, scalar context, mitigation mode, non-null `Penetration`, nullable `CriticalStrike` override |
| `DamageType` | Built-ins `PHYSICAL`, `FIRE`, `ICE`, `LIGHTNING`, `POISON`, `ARCANE`, `TRUE`; validated custom types use lowercase namespaced IDs (`namespace:key`) |
| `DamageModifier` | Namespaced ID, integer priority, explicit scope (`GLOBAL`, `SOURCE`, `TARGET`, `DAMAGE_TYPE`), scope key, operation (`ADDITIVE`, `MULTIPLICATIVE`, `MITIGATION`) and value evaluator |
| `DamageProfile` | Profile ID, flat armor, per-type resistance fractions `[0,1]`, `DamageLimits`, non-null `CriticalStrike`; built-in `nexus:default` |
| `DamageLimits` | Global `maxDamage` and optional per-type caps; effective cap is the smallest applicable cap |
| `DamageTraceEntry` | One ordered modifier evaluation entry |
| `DamageCalculation` | `CALCULATED` or `REJECTED`; requested, after-additive, after-multiplicative, after-critical, after-mitigation and final amounts; critical diagnostic (`CriticalStrikeResult`); effective armor/resistance after penetration; ordered trace; reason |
| `DamageResult` | `APPLIED`, `CANCELLED`, `INVALID`, `TARGET_UNAVAILABLE` or `FAILED`; request, calculation, observed `eventAdjustedAmount`, measured `observedHealthDelta`, reason |
| `CriticalStrike` | Immutable critical configuration: `enabled`, chance in `[0,1]`, multiplier in `[1,10]`; `DISABLED` is the default |
| `CriticalStrikeResult` | Immutable critical stage diagnostic: `enabled`, `triggered`, effective `chance`/`multiplier`, deterministic `roll` (`null` when disabled) |
| `Penetration` | Immutable request penetration: armor in `[0, 1_000_000]`, resistance fraction in `[0, 1]`; `NONE` is the default |
| `DamageCalculationEvent` | Immutable observation event carrying request and calculation |
| `DamageAppliedEvent` | Immutable observation event carrying completed result |
| `CombatRegistration` | Closeable registration handle removing only its own registration |
| `ProfileReloadResult` | Success flag, active profile count, bounded error list |
| `DamageMitigationMode` | `PAPER_VANILLA`, `BYPASS_CUSTOM_MITIGATION`, `NEXUS_CUSTOM` |

Request validation in the `DamageRequest` constructor rejects null required fields, invalid IDs, non-finite/negative/oversized base damage, context maps above 32 entries, invalid context keys and non-finite or out-of-range context values. Context is restricted to `String -> Double` scalars (absolute value at most `1_000_000`). A null `profileId` selects `nexus:default`. `CriticalStrike` and `Penetration` validate all of their numeric inputs at construction (finite and in range; NaN, infinity, negative and out-of-range values are rejected). A null request `critical` inherits the profile critical configuration. `DamageRequest.simple(...)` helpers create default requests with no penetration and profile-inherited critical.

### API compatibility and migration

M2a extends three public records with new components: `DamageRequest` adds `penetration` and `critical`; `DamageProfile` adds `critical`; `DamageCalculation` adds `afterCritical`, `critical`, `effectiveArmor` and `effectiveResistance`. Their canonical record constructor signatures changed, so consumers must recompile against the updated `nexus-api`. Compatibility constructors preserve the previous argument shapes as overloads:

- `DamageRequest` retains the 10-argument constructor (no penetration, critical `null` = profile inheritance) and adds an 11-argument constructor (explicit penetration, critical `null`).
- `DamageProfile` retains the 4-argument constructor, which sets `CriticalStrike.DISABLED`.
- `DamageCalculation` retains the 8-argument constructor, which sets `afterCritical = afterMultiplicative`, disabled critical, and effective armor/resistance `0.0`.

New accessors are additive. Record `equals`/`hashCode`/`toString` include the new components. Existing profiles and requests that use the old shapes keep disabled critical and no penetration, so no default behaviour changes silently. The API remains `0.1.0-SNAPSHOT` while PR #9 is unmerged and unreleased; compatibility tests lock the old constructor shapes.

`CombatApi` thread and error contracts:

- `calculate(request)` is synchronous and pure. It uses immutable snapshots and returns a rejected `DamageCalculation` for unsupported damage types, unknown profiles, modifier exceptions/invalid output, invalid critical roll or engine shutdown. It never mutates entities or matches Paper state.
- `apply(request)` is asynchronous and returns a `CompletableFuture<DamageResult>` without blocking. Domain outcomes always complete the future with a `DamageResult`. The future completes exceptionally with `IllegalStateException` only when the engine is disabled or a modifier tries to submit recursive damage.
- Registration fails after close, on duplicate IDs, ambiguous scopes or limit exhaustion; handles are idempotent.
- `reloadProfiles()` returns a future; a full queue fails with `RejectedExecutionException`, shutdown/not-started fails with `IllegalStateException`.

## Damage calculation pipeline

The calculation engine is pure Java: no Bukkit/Paper access, entity access, task scheduling, database I/O or world mutation.

1. Validate the request (already validated by construction), supported damage type and profile snapshot.
2. Resolve the effective critical configuration: non-null request `critical` overrides `profile.critical()` (including an explicit disabled override); null request `critical` inherits the profile.
3. Snapshot the modifier registry without holding locks during modifier evaluation.
4. Filter modifiers by scope in deterministic order: ascending integer `priority`, then operation class `ADDITIVE < MULTIPLICATIVE < MITIGATION`, then ascending namespaced `id`. Evaluated entries are recorded in this order in the trace.
5. Evaluate each modifier with a per-engine thread-local recursion guard. `TRUE` damage and `BYPASS_CUSTOM_MITIGATION` skip `MITIGATION`-stage modifiers (they are not evaluated or traced). Modifier exceptions or invalid output reject the calculation.
6. Apply additive, multiplicative, critical, mitigation/penetration and caps in that exact order.
7. Arithmetic uses `double` and clamps every stage to `[0, 1_000_000]`; negative intermediate values become `0`. Non-finite arithmetic rejects the calculation.

Arithmetic rules:

- **Additive:** flat damage points. `additiveSum` is the sum of additive modifier values; `afterAdditive = clamp(base + additiveSum)`. Additive values must be finite and within `[-1_000_000, 1_000_000]`.
- **Multiplicative:** percentage change. Each value must be in `[-100, 100]`; its factor is `1 + value / 100`. Factors are multiplied (`multiplicativeFactor`); `afterMultiplicative = clamp(afterAdditive * multiplicativeFactor)`.
- **Critical:** runs after multiplicative modifiers and before mitigation, penetration and caps. See the critical-strike semantics below.
- **Mitigation modifiers:** fractional reductions. Each value must be in `[0, 1]`; its factor is `1 - value`. Factors are multiplied (`mitigationFactor`); the result is clamped before profile armor is applied.
- **Profile armor with penetration:** flat damage-point subtraction of `effectiveArmor`; `max(0, amount - effectiveArmor)`.
- **Resistance with penetration:** fraction in `[0, 1]`; `amount * (1 - effectiveResistance)`. `TRUE` damage cannot have a resistance entry and bypasses Nexus resistance.
- **Caps:** `finalAmount = min(afterMitigation, min(profile max-damage, per-type cap if present))`, clamped to `[0, 1_000_000]`. Caps never increase damage and apply to every mode, including `TRUE`, and are applied after critical calculation.
- **Final caps/amounts:** `afterMitigation` is clamped to upper and lower bounds (`clamp`), caps use `min`, and `finalAmount = clamp(capped)`. Zero-damage results are valid calculations; the Paper adapter treats zero calculated damage as `CANCELLED` without calling `damage()`.

### Critical-strike semantics

- **Configuration:** `CriticalStrike(enabled, chance, multiplier)` is opt-in. The built-in default and any profile without a `critical` section use `CriticalStrike.DISABLED` (`enabled=false`, chance `0.0`, multiplier `1.0`). A non-null request `critical` overrides the profile, including an explicit disabled override; a null request `critical` inherits the profile. Chance must be finite in `[0, 1]`; multiplier must be finite in `[1, 10]`. Values outside these ranges, NaN and infinity are rejected at construction or YAML validation.
- **Roll:** when enabled, the engine obtains a deterministic roll in `[0, 1)` from the immutable request. The canonical UTF-8 key is the pipe-separated sequence `requestId|targetId|sourceActorId-or-|sourceEntityId-or-|sourceModule-or-|damageTypeId|baseAmountBitsHex|profileId|mitigationMode|sorted context`, with placeholder `-` for absent source fields and each sorted context entry encoded as `key=valueBitsHex;`. The roll is the first 64 bits of `SHA-256(key)`, shifted right by 11 bits, multiplied by `2^-53`. It uses no shared random state, wall-clock time or process state, so identical requests produce identical rolls on every thread and JVM.
- **Trigger rule:** `triggered = enabled && roll < chance`. Chance `0.0` never triggers; chance `1.0` always triggers because the roll is strictly less than one. Multiplier `1.0` is valid and leaves the amount unchanged while recording a triggered critical. A disabled configuration never triggers and records `roll = null`; chance and multiplier are still recorded in the diagnostic result. An invalid roll (non-finite, outside `[0, 1)`, or an exception from the roll source) rejects the calculation.
- **Amount and ordering:** `afterCritical = triggered ? clamp(afterMultiplicative * multiplier) : afterMultiplicative`. The stage order is additive modifiers -> multiplicative modifiers -> critical -> mitigation/penetration -> caps. Critical is not mitigation, so it applies to `TRUE` damage as well. Caps are applied after the critical calculation.
- **Determinism and testing:** production uses package-private `DeterministicCriticalRollSource`; an internal `CriticalRollSource` seam and an engine test constructor inject fixed rolls for boundary tests. No nondeterministic randomness is used in unit tests.
- **Caller note:** because the roll is derived from the request, reusing the exact same request (including `requestId`) and snapshot produces the same critical outcome. Callers that want independent rolls per hit must use distinct request IDs or request data.

### Penetration semantics

- **Configuration:** `Penetration(armorPenetration, resistancePenetration)` is carried by every request (never null; default `Penetration.NONE`). Armor penetration is a flat damage-point value in `[0, 1_000_000]`; resistance penetration is a fraction in `[0, 1]`. NaN, infinity, negative and out-of-range values are rejected.
- **Effective mitigation:** during `NEXUS_CUSTOM` calculation only,
  `effectiveArmor = max(0, profile.armor - armorPenetration)` and
  `effectiveResistance = max(0, profile.resistance(damageType) - resistancePenetration)`.
  Profile armor is already in `[0, 1_000_000]` and resistance in `[0, 1]`, so effective values are clamped to those valid ranges. Penetration greater than the target value clamps to zero and never produces negative armor, negative resistance or negative damage.
- **Order in `NEXUS_CUSTOM`:** registered mitigation-stage modifiers are evaluated first into `mitigationFactor`; `mitigated = clamp(afterCritical * mitigationFactor)`; effective armor is subtracted with a zero floor: `afterArmor = max(0, mitigated - effectiveArmor)`; effective resistance is applied: `afterMitigation = clamp(afterArmor * (1 - effectiveResistance))`; caps produce `finalAmount`.
- **Scope:** penetration reduces only profile armor and resistance in `NEXUS_CUSTOM` calculation. It does not reduce mitigation-stage modifiers, caps, Paper vanilla armor/potion effects, protection listeners or invulnerability. `PAPER_VANILLA` computes without profile armor/resistance and therefore ignores penetration (effective values are recorded as `0.0`). `BYPASS_CUSTOM_MITIGATION` skips all Nexus mitigation, including mitigation modifiers, profile armor/resistance and penetration. `TRUE` bypasses Nexus mitigation and penetration consistently in every mode (recorded effective values `0.0`) while keeping caps and Paper's normal cancellation/target safety.
- **Finite non-negative guard:** every intermediate stage checks for non-finite values and rejects the calculation; all outputs are clamped to `[0, 1_000_000]`.

Mitigation mode semantics:

| Mode | Nexus modifier/critical stages | Nexus profile armor/resistance and penetration | Paper normal damage path |
|---|---|---|---|
| `PAPER_VANILLA` | Additive, multiplicative, critical, mitigation modifiers | Not applied by Nexus; penetration ignored (effective values `0.0`) | Always used; vanilla armor, potion effects, invulnerability and listeners still apply |
| `BYPASS_CUSTOM_MITIGATION` | Additive, multiplicative, critical; mitigation modifiers skipped | Not applied by Nexus; penetration ignored (effective values `0.0`) | Always used; does not bypass Paper cancellation, invulnerability or protection listeners |
| `NEXUS_CUSTOM` | Additive, multiplicative, critical, mitigation modifiers, then profile armor/resistance after penetration | Applied in pure calculation: mitigation modifiers, then effective armor subtraction, then effective resistance | Not used for apply; `apply()` rejects with `INVALID` |
| `TRUE` damage (any mode) | Additive, multiplicative, critical; mitigation modifiers skipped | Bypassed (profile armor/resistance and penetration ignored; effective values `0.0`) | Normal path used where mode supports apply; Paper cancellation, invulnerability and protection listeners still apply; caps still apply |

For `NEXUS_CUSTOM`, pure calculation computes `mitigated = clamp(afterCritical * mitigationFactor)`, `afterArmor = max(0, mitigated - effectiveArmor)`, `afterMitigation = clamp(afterArmor * (1 - effectiveResistance))`. `CombatApi.apply` rejects `NEXUS_CUSTOM` with status `INVALID` and reason `NEXUS_CUSTOM mitigation is calculation-only and cannot be applied`. M2a does not claim a safe Paper path that avoids duplicate vanilla armor/resistance.

Modifier scopes:

- `GLOBAL`: all requests; no scope key allowed.
- `SOURCE`: matches request `sourceActorId` or `sourceEntityId`; scope key must be canonical UUID text.
- `TARGET`: matches request `targetId`; canonical UUID text.
- `DAMAGE_TYPE`: matches request damage type ID; must reference a supported/registered damage type at registration time.

Recursive damage submission from a modifier evaluation is blocked: nested `calculate()` returns a rejected calculation with `Recursive damage submission is not allowed`; nested `apply()` returns a failed future with an `IllegalStateException` carrying the same message. Modifier evaluation runs without internal locks. Exceptions and invalid values fail closed with bounded reasons.

## Result and Paper application semantics

`DamageResult` never reports calculated damage as actual damage. It keeps the calculation, event-adjusted amount and measured health delta separate:

- **`INVALID`:** calculation rejected (unknown profile, unsupported type, modifier failure, invalid critical roll) or an unsupported application mode (`NEXUS_CUSTOM`). The adapter is not called.
- **Capacity rejection (`FAILED`):** when `maxPendingApplications` is reached, `apply()` completes with `FAILED` and reason `Pending damage application limit reached (maximum N)`. No adapter call is made and work is not silently queued.
- **`TARGET_UNAVAILABLE`:** target UUID is missing, invalid, dead, not `Damageable`, or its entity scheduler is retired; measured and event values are null.
- **`CANCELLED`:** Paper's `EntityDamageEvent` was observed as cancelled (`reason`: `Paper damage event was cancelled`), zero calculated damage was declined without calling `damage()` (`Calculated damage is zero; no damage was applied`), or no event was observed and no valid health loss was measured (`Paper did not fire a damage event and no health loss was observed (invulnerability frame or other rejection)`). `eventAdjustedAmount` is null; measured health delta is retained when readable (often `0.0`). Paper does not expose a reliable invulnerability/rejection flag; the last reason states possibilities and does not claim to distinguish them.
- **`APPLIED`:** an observed non-cancelled correlated event supplies a finite non-negative `eventAdjustedAmount` from `EntityDamageEvent.getFinalDamage()` (after listener and vanilla event modifications); or, when no event was observed but measured health loss is positive, `eventAdjustedAmount` is null. `observedHealthDelta` is `health before - health after` when both reads are valid, otherwise null. The target may still lose less health than calculated due to absorption, armor, invulnerability frames or other listeners.
- **`FAILED`:** adapter scheduling/application failure, ambiguous event attribution (`Paper damage event attribution was ambiguous; event outcome was not attributed`, with `eventAdjustedAmount` null and measured health delta retained when readable), adapter returned no result or no cancellation handle, pending application rejected at capacity, or plugin shutdown completed a pending request with reason `NexusCombat is disabled`.

Paper adapter flow (`PaperCombatTargetAdapter`):

1. `apply()` may be called from any thread. It registers a pending application and schedules a global-region scheduler task. Each application gets a unique correlation UUID (`new UUID(0x4E45585553434F4DL, monotonic sequence)`) used only for event correlation. It returns a cancellation handle immediately. Synchronized `PaperApplication` state enforces at-most-once transitions: `entityScheduled`, `damageDispatched`, `cancelled`, `finished`; `finish()` is a no-op after cancel and `cancel()` is a no-op after finish, so cancellation and completion cannot both complete or dispatch work.
2. The global-region task resolves the UUID with `Server#getEntity(UUID)`, checks `isValid()`, `isDead()` and `instanceof Damageable`, then calls `beginEntitySchedule()` (at most once) and schedules an entity-scheduler task and registers a retirement callback. Stopped applications do not schedule further work; late task handles are cancelled if the application stopped.
3. The entity-scheduler task checks stopped state, calls `beginDamageDispatch()` (at most once), re-checks validity, reads health before damage, creates `DamageSource.builder(org.bukkit.damage.DamageType.GENERIC)` with `withDamageContext` setting the Adventure pointer `Pointer.pointer(UUID.class, Key.key("nexus", "combat_application"))` to the correlation UUID, installs a thread-local `DamageEventCapture`, and calls `Damageable.damage(amount, damageSource)` exactly once. After the call it removes the capture, measures health delta and resolves the captured event.
4. A `MONITOR`-priority `EntityDamageEvent` listener with `ignoreCancelled = false` only observes events while a thread-local capture is active. It reads target UUID, event cancellation, `getFinalDamage()` and the correlation pointer from the damage source context, and passes them to `DamageEventCapture.observe`, which ignores other entities. It never mutates or cancels the event and swallows observation exceptions so Paper damage handling is unaffected. External listeners at earlier priorities may modify or cancel the damage.
5. `DamageEventCapture` resolves attribution: exactly one correlated event is `EXACT` (uncorrelated nested events are ignored when an exact match exists); more than one correlated event is `AMBIGUOUS`; with no correlated event, exactly one uncorrelated target event is `FALLBACK_UNCORRELATED` (only for a server that strips the pointer); more than one uncorrelated target event is `AMBIGUOUS`; none is `NONE`.
6. Outcome mapping: a matched cancelled observation maps to `CANCELLED`; a matched non-cancelled observation maps to `APPLIED` with its safe finite non-negative `finalDamage` as `eventAdjustedAmount`; `AMBIGUOUS` maps to `FAILED` with no event attribution and retains only the measured health delta; `NONE` with positive health delta maps to `APPLIED` with null event amount; `NONE` with no positive health delta maps to `CANCELLED` with the honest no-event/no-health-loss reason. Cancellation or shutdown never triggers a retry or second damage call.

The adapter never uses deprecated `EntityDamageEvent.DamageModifier`, never blocks a server/entity thread with `.get()`/`.join()`, never sleeps, never accesses Bukkit entities from arbitrary worker threads, and never duplicates vanilla and custom mitigation. It re-checks the entity after scheduling so removal between submission and execution yields `TARGET_UNAVAILABLE`. Nested same-entity events are verified on Paper 26.3-277: a nested damage call during a listener produced two events, and the outer application reported only its correlated outer event (`outerFinal=10.0`, `nestedFinal=3.0`, result `eventAdjustedAmount=10.0`) with measured health delta `13.0` reflecting both actual hits.

## Events

Uses the existing NexusCore `EventBus`. Events are immutable observation records; there are no mutable or cancellable engine events. Cancellation stays in the Paper damage layer.

- `DamageCalculationEvent(request, calculation)` is published synchronously on the caller thread for every `calculate()` call and every accepted `apply()` attempt (including rejection/unsupported/INVALID/capacity outcomes) while the engine is active. Calls rejected because the engine is disabled or because of recursive modifier submission do not publish events.
- `DamageAppliedEvent(result)` is published synchronously on whichever thread completes the application: the Paper entity/region thread for normal Paper completion, the closing thread during engine/plugin shutdown, or the adapter callback thread for other outcomes. It is published for every completed outcome, including `INVALID`, capacity failures, ambiguous failures and shutdown failures.

Event publication failures (for example a closed or failing bus) are logged as warnings and do not change calculation or application results. Event subscriptions are closeable through NexusCore `Subscription`. Observation events never call `apply()` or `damage()` themselves, so listening to events cannot cause a second application.

## Threading guarantees

- **Calculation:** synchronous on the calling thread; lock-free snapshot reads and no lock held while invoking modifiers. Safe from any thread.
- **Application:** `apply()` returns immediately; no Bukkit entity access occurs on the caller thread. Entity lookup/validation/scheduling use Paper's global-region scheduler, and damage/health work uses the target entity scheduler (`Entity#getScheduler()`). Completion callbacks run on the completing thread (entity/region thread for Paper completion).
- **Profile I/O:** parsing and file reads run on one engine-owned daemon worker (`NexusCombat-Profiles`) with a bounded queue (`maxQueuedProfileTasks`, default 16). Initial load and reloads run FIFO; the Paper server thread never performs profile file I/O. Reload snapshots publish atomically under a short state lock; calculations already in progress keep their immutable snapshot.
- **Callbacks:** callers and event listeners must not block, sleep or perform entity/world work off-thread. Schedule Paper work with the correct scheduler from async callbacks.
- **Shutdown:** idempotent. Service is unregistered first by the module, then pending applications have handles cancelled and futures completed `FAILED`, the Paper adapter cancels active tasks and unregisters its listener, the profile executor drains up to 1 second then cancels remaining work and interrupts its worker, custom registries are cleared and profiles reset to `nexus:default`.

No production code calls `.get()`/`.join()` on scheduler threads, sleeps on server threads or performs database I/O.

## Configuration schema (version 1)

Profiles live in `plugins/NexusCombat/profiles/*.yml`, one profile per file; non-`.yml` files and subdirectories are ignored. Example: [docs/examples/combat/armored_target.yml](../examples/combat/armored_target.yml).

```yaml
schema-version: 1
id: nexus:armored_target
armor: 20.0
resistances:
  physical: 0.0
  fire: 0.15
limits:
  max-damage: 100000.0
  type-caps:
    fire: 5000.0
critical:
  enabled: true
  chance: 0.25
  multiplier: 1.5
```

Fields:

- `schema-version`: required integer `1`.
- `id`: required lowercase namespaced ID `namespace:key`; `nexus:default` is reserved for the built-in profile.
- `armor`: optional finite number in `[0, 1_000_000]`; default `0.0`.
- `resistances`: optional mapping from damage type key to finite fraction `[0, 1]`; default empty.
- `limits`: optional mapping with `max-damage` (default `1_000_000.0`, range `[0, 1_000_000]`) and optional `type-caps` mapping damage type keys to caps in `[0, 1_000_000]`.
- `critical`: optional mapping for the profile critical-strike configuration. If absent, the profile uses `CriticalStrike.DISABLED` and existing behaviour is unchanged. When present, `enabled` is a required boolean; `chance` is optional finite number in `[0, 1]` defaulting to `0.0`; `multiplier` is optional finite number in `[1, 10]` defaulting to `1.0`. Unknown fields, duplicate keys, non-string keys, non-boolean `enabled` and non-finite or out-of-range numbers reject the whole profile snapshot. A request's non-null `critical` overrides the profile value, including explicit disable.

Damage type keys are lowercase built-ins (`physical`, `fire`, `ice`, `lightning`, `poison`, `arcane`) or registered custom namespaced IDs (`namespace:key`). `true` (for example quote it as `'true'` in `type-caps`) is allowed for caps but rejected for resistances. Unquoted YAML `true` is parsed as a boolean key and rejected as a non-string field name; quote it.

Strict validation rejects unknown fields, duplicate YAML keys, non-string keys, non-mapping roots, multiple documents, empty/malformed YAML, invalid IDs, non-finite numbers (`.nan`, `.inf`), out-of-range numbers, unsupported damage types, TRUE resistances, duplicate profile IDs across files, tags/object construction attempts and files exceeding bounds. YAML is parsed into plain map/list/scalar values with SnakeYAML Engine; no scripts, expressions, reflection or arbitrary Java execution are allowed.

Reload is atomic: any error rejects the whole candidate snapshot and reports bounded file/field errors (`file: field: message`), keeping the last-known-good snapshot and its count. A failed initial load keeps only `nexus:default`. The profile directory is created if absent. Successful reload publishes a new immutable snapshot; valid profile files are limited to `maxProfiles - 1` because the built-in default counts toward the profile limit.

## Resource and concurrency limits (M2a defaults)

| Limit | Default |
|---|---|
| Active modifiers | 256 |
| Damage types (including 7 built-ins) | 64 |
| Profiles (including built-in default) | 64 |
| Pending damage applications | 128 |
| `.yml` profile files (configured cap; effective cap with 64 profiles including default is 63) | 64 |
| Profile file bytes | 65,536 |
| YAML code points per file | 65,536 |
| YAML collection aliases per file | 20 |
| Queued profile tasks | 16 |
| Scalar context entries per request | 32 |
| Base/final damage and context value magnitude | `1_000_000.0` |
| Armor and armor penetration magnitude | `1_000_000.0` |
| Critical chance / resistance penetration | `[0.0, 1.0]` |
| Critical multiplier | `[1.0, 10.0]` |
| Reported profile errors | 32 (+ omission marker) |
| Result reason length | 500 characters |

No executor is created per request; the engine owns one bounded profile executor. Capacity exhaustion is explicit (`FAILED` result or failed future with `RejectedExecutionException`); work is never silently discarded. There is no static global engine state.

## Lifecycle

1. Paper loads NexusCombat after NexusCore (`load: BEFORE`, required, `join-classpath: true`).
2. `NexusCombatPlugin.onEnable` loads `NexusApi` from Paper's `ServicesManager`. If missing, it logs an error and disables NexusCombat through Paper.
3. It creates `PaperCombatTargetAdapter` (registers the damage monitor listener), constructs `CombatEngine` with `CombatLimits.defaults()` and starts `CombatModule`. `CombatModule.start()` registers the engine in the NexusCore service registry under `nexus:combat` and starts asynchronous initial profile loading from `plugins/NexusCombat/profiles`. Start is idempotent; a registration failure closes any partial state and disables the plugin.
4. `onDisable` calls `CombatModule.close()` (unregister service, close engine) and closes the adapter defensively, then logs `NexusCombat disabled.`.
5. NexusCombat does not manually enable/disable other plugins and has no commands, permissions, database access or standalone scheduler tasks.

## Tests and staging verification

Commands (Java 25; no system Java was installed in the development environment, so a temporary Temurin JDK `25.0.5.1+2` was used via `JAVA_HOME`/`PATH`):

```bash
./gradlew clean build --no-daemon --console=plain
./gradlew :nexus-combat:test --rerun-tasks --no-daemon --console=plain
```

Executed results (2026-12-22, M2a acceptance branch `feature/m2-combat-acceptance`):

- `./gradlew clean build --no-daemon --console=plain` — `BUILD SUCCESSFUL`. Totals: 28 `nexus-common` + 47 `nexus-core` + 37 `nexus-skills` + 106 `nexus-combat` = **218 tests passed**, 0 failed/errored/skipped.
- `nexus-combat` 106 tests cover the M2.1 baseline plus M2a critical-strike boundaries (disabled, zero chance, guaranteed critical, chance boundaries, multiplier boundaries, invalid values, deterministic results, additive/multiplicative interaction, caps after critical, TRUE damage), penetration (none/partial/full/greater-than-target, zero armor/resistance, maximum values, negative/non-finite, multiple mitigation sources, critical interaction, caps, TRUE, all mitigation modes), callback/event contracts, profile critical YAML validation and atomic reload last-known-good, Paper-free capture attribution (exact, single-uncorrelated fallback, ambiguity, nested/unrelated events), and double-application regression tests (at-most-once dispatch, concurrent raw completion, observation does not dispatch, cancellation/shutdown no extra application).
- JAR: `nexus-combat/build/libs/nexus-combat-0.1.0-SNAPSHOT.jar` (406,976 bytes, 305 entries, 250 classes): 0 `io/github/zuyanh445/nexus/api/` classes, 0 unrelocated `org/snakeyaml/` entries, 255 entries under relocated `io/github/zuyanh445/nexus/combat/libs/snakeyaml/`, 0 Paper/Bukkit/SLF4J classes, 4 `META-INF/third-party/` entries, expanded `paper-plugin.yml` (`NexusCombat`, `api-version: '26.3'`, `NexusCore` dependency `load: BEFORE`, `required: true`, `join-classpath: true`) and `nexus-module.yml` (`schema-version: 1`, `id: nexus-combat`, `version: 0.1.0-SNAPSHOT`, `nexus-api: '>=0.1.0 <0.2.0'`, requires `nexus-core`). Offline validation of both `nexus-core` and `nexus-combat` descriptors with `ModuleMetadataParser`/`ModuleDependencyValidator` against API `0.1.0` returned `VALIDATION_ERRORS=[]`. `nexus-core` JAR (12,868,690 bytes, 586 entries) contains the 23 combat API classes (plus 1 `NexusApi` and 1 `SkillsApi`); `nexus-api` JAR contains the same 23 combat classes.
- Staging on disposable local Paper `26.3-277` (`26.3.build.277-stable`, SHA-256 `7b1ede07...c425`) with Java `25.0.5.1+2`, bound to `127.0.0.1:25599`, with NexusCore, NexusCombat and a temporary external probe plugin (not committed): service `nexus:combat` resolved with `CombatApi` class origin `nexus-core-0.1.0-SNAPSHOT.jar`, 7 built-in types and 2 profiles loaded, default critical disabled, 28 probe checks passed with `failures=0`, exit code 0, no errors. Evidence:
  - Critical/penetration calculations: profile `nexus:staging` armor 20.0, fire resistance 0.5, critical enabled chance 1.0 multiplier 2.0. Request `fire` base 100.0 with no penetration: `afterAdditive=100.0`, `afterMultiplicative=100.0`, `afterCritical=200.0`, roll `0.2007267471029649`, effective armor 20.0, effective resistance 0.5, `afterMitigation=90.0`, `final=90.0`; repeated identical request produced the same roll. Partial penetration armor 8.0 / resistance 0.2 produced effective 12.0 / 0.3 and final 131.6. Full penetration produced effective 0.0 / 0.0 and final 200.0. Explicit request critical disabled overrode the profile (afterCritical 100.0, roll null) and produced final 61.599999999999994. `TRUE` damage with critical enabled produced `afterCritical=200.0`, effective armor/resistance 0.0, final 200.0. `NEXUS_CUSTOM` apply remained rejected `INVALID` with reason `NEXUS_CUSTOM mitigation is calculation-only and cannot be applied`.
  - Paper application: normal Zombie apply `APPLIED` calculated 5.0 / eventAdjusted 5.0 / healthDelta 5.0 (health 20.0 -> 15.0, 1 event added). Listener modification to 3.0: `APPLIED` calculated 10.0 / eventAdjusted 3.0 / healthDelta 3.0 (health 20.0 -> 17.0). Listener cancellation: `CANCELLED` calculated 10.0 / eventAdjusted null / healthDelta 0.0, reason `Paper damage event was cancelled`, health 20.0 -> 20.0, 1 event observed. Missing target, non-damageable item and target removed during scheduling all returned `TARGET_UNAVAILABLE` with the expected reason and 0 events for the item/removed cases.
  - Repeated requests and invulnerability frame: first request `APPLIED` calculated/eventAdjusted/healthDelta 2.0 (health 20.0 -> 18.0, ticks 18). Immediate second request: `CANCELLED` calculated 2.0 / eventAdjusted null / healthDelta 0.0, 0 damage events added, reason `Paper did not fire a damage event and no health loss was observed (invulnerability frame or other rejection)`, health 18.0 -> 18.0, ticks 18 -> 15. Third request after a 500 ms wait (no forced tick clearing) with target ticks 0: `APPLIED` calculated/eventAdjusted/healthDelta 2.0 (health 18.0 -> 16.0).
  - Nested same-entity correlation: outer request calculated 10.0; during a listener, a nested 3.0 damage call fired for the same entity. Two events were observed (`outerFinal=10.0`, `nestedFinal=3.0`); the outer result was `APPLIED` with calculated 10.0, eventAdjusted 10.0, healthDelta 13.0 (health 20.0 -> 7.0), proving the outer result reported its correlated event and not the nested event, and only one outer damage application occurred.
  - Atomic reload: before invalid reload calculation final was 131.6. Adding `broken.yml` (`unknown` field plus critical multiplier out of range) failed with `success=false`, count 2, errors `[broken.yml: unknown: unknown field, broken.yml: critical.multiplier: must be between 1.0 and 10.0]`, and final stayed 131.6. A valid updated profile (armor 10.0, fire resistance 0.1, critical chance 0.0, multiplier 3.0, pen armor 8.0/res 0.2) reloaded `success=true` with afterCritical 100.0, hit not triggered, effective armor 2.0, effective resistance 0.05, final 93.1.
  - Event observation and shutdown: Probe recorded 9 direct `calculate()` calls and 11 accepted `apply()` calls, 20 `DamageCalculationEvent`s (9 + 11) and 11 `DamageAppliedEvent`s, matching calls exactly (no duplicate application from event observation). A pending application submitted on the server thread returned `done=false`; during plugin disable the pending future completed `FAILED` with reason `NexusCombat is disabled`, calculation 4.0, eventAdjusted null, healthDelta null; log showed `NexusCombat disabled.`, `NexusCore runtime stopped cleanly`, `NexusCore disabled.`; a shutdown hook confirmed `service_present_after_shutdown=false`; exit code 0 and no errors. Details are in [DEVELOPMENT_LOG.md](../development/DEVELOPMENT_LOG.md).

## Known limitations (M2a)

- `NEXUS_CUSTOM` is calculation-only; `apply()` is explicitly rejected. No custom armor parity or vanilla-mitigation suppression path is claimed.
- All applied damage uses Paper `minecraft:generic` damage type (`DamageSource.builder(DamageType.GENERIC)`). Paper's own armor, potion effects, invulnerability frames, absorption, difficulty and listeners still affect applied damage; `eventAdjustedAmount` and `observedHealthDelta` report what was observed, not a guarantee.
- Paper's `Damageable#damage(double, DamageSource)` returns `void` and exposes no reliable invulnerability-frame or rejection flag. When no event fires and health does not drop, the result is `CANCELLED` with reason `Paper did not fire a damage event and no health loss was observed (invulnerability frame or other rejection)`; the engine cannot distinguish invulnerability frames from other no-event rejections. Zero health delta can also occur with absorption or other effects.
- Event attribution depends on Paper preserving the Adventure damage context pointer on the `DamageSource`. Exact correlation was verified on Paper 26.3-277 including nested same-entity damage. If the pointer is stripped, attribution falls back only when exactly one uncorrelated target event is observed; two or more uncorrelated events are `AMBIGUOUS` and produce `FAILED` with no event attribution (measured health delta retained). If a listener reuses the same `DamageSource` (with the same pointer) for nested damage, the two correlated events are also `AMBIGUOUS` and fail without attribution. No exact event attribution is claimed in ambiguity.
- `EntityDamageEvent.getFinalDamage()` semantics follow Paper's event definition; absorption, post-event processing and nested damage may make measured health delta differ from event final damage.
- Critical rolls are deterministic functions of the immutable request. Reusing the exact same request and snapshot (including identical `requestId`) yields the same roll and critical outcome; callers needing independent rolls per hit must vary the request ID or other request data.
- Pending applications complete only when Paper fires the entity scheduler task/callback. Shutdown cancels pending handles, completes their futures `FAILED`, and does not wait for entity tasks to run. Cancellation/shutdown never triggers a retry or extra damage call.
- Profile error reporting is bounded (32 entries + omission marker); alias limit applies to YAML collection aliases enforced by SnakeYAML Engine; file byte/code-point limits bound scalar content.
- `Source` scope matches either `sourceActorId` or `sourceEntityId`; there is no attacker attribution in the Paper `DamageSource` because the public request may have no source entity and M2a uses the generic damage source.
- Public record canonical constructor signatures changed in M2a; old constructor call shapes remain as compatibility overloads and consumers must recompile. No lower-bound fields, item/stat integration, database persistence of profiles or stats, commands/permissions, real player connection in staging, MythicMobs/MMOItems integration or production deployment. The staging probe was temporary and is not committed.
- NexusMobs is Planned and not implemented in this milestone.
