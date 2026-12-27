# NexusCombat Specification

**Status: Implemented (M2a NexusCombat foundation, 2026-12-22; M2a acceptance follow-up complete, 2026-12-23; initial M2.1 foundation 2026-12-20). PR #10 merged into `main` as `04460c9`; CI run 51550957493 passed on pre-merge head `41ac8d6` and CI run 52125524512 passed on `04460c9`. NexusMobs remains Planned.**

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
| `CombatApi` | Service contract: `calculate`, `apply`, `damageTypes`, `profiles`, `profile`, `registerDamageType`, `registerModifier`, `registerPreApplicationInterceptor`, `reloadProfiles`; `PRE_APPLICATION_DECISION_ELAPSED_LIMIT_MILLIS = 50L` (elapsed-time acceptance limit, not a timeout) |
| `DamageRequest` | Request ID, optional source actor/entity UUID, optional namespaced source module, target UUID, `DamageType`, base amount, profile ID, scalar context, mitigation mode, non-null `Penetration`, nullable `CriticalStrike` override |
| `DamageType` | Built-ins `PHYSICAL`, `FIRE`, `ICE`, `LIGHTNING`, `POISON`, `ARCANE`, `TRUE`; validated custom types use lowercase namespaced IDs (`namespace:key`) |
| `DamageModifier` | Namespaced ID, integer priority, explicit scope (`GLOBAL`, `SOURCE`, `TARGET`, `DAMAGE_TYPE`), scope key, operation (`ADDITIVE`, `MULTIPLICATIVE`, `MITIGATION`) and value evaluator |
| `DamageProfile` | Profile ID, flat armor, per-type resistance fractions `[0,1]`, `DamageLimits`, non-null `CriticalStrike`; built-in `nexus:default` |
| `DamageLimits` | Global `minDamage`/`maxDamage` and optional per-type `typeMinimums`/`typeCaps`; effective cap is the smallest applicable cap, effective lower bound is the largest applicable minimum; the 2-argument compatibility constructor sets `minDamage = 0.0` and empty `typeMinimums` |
| `DamageTraceEntry` | One ordered modifier evaluation entry |
| `DamageCalculation` | `CALCULATED` or `REJECTED`; requested, after-additive, after-multiplicative, after-critical, after-mitigation and final amounts; critical diagnostic (`CriticalStrikeResult`); effective armor/resistance after penetration; ordered trace; reason |
| `DamageResult` | `APPLIED`, `CANCELLED`, `INVALID`, `TARGET_UNAVAILABLE`, `FAILED` or `VETOED`; request, calculation, observed `eventAdjustedAmount`, measured `observedHealthDelta`, reason |
| `CriticalStrike` | Immutable critical configuration: `enabled`, chance in `[0,1]`, multiplier in `[1,10]`; `DISABLED` is the default |
| `CriticalStrikeResult` | Immutable critical stage diagnostic: `enabled`, `triggered`, effective `chance`/`multiplier`, deterministic `roll` (`null` when disabled) |
| `Penetration` | Immutable request penetration: armor in `[0, 1_000_000]`, resistance fraction in `[0, 1]`; `NONE` is the default |
| `DamageCalculationEvent` | Immutable observation event carrying request and calculation |
| `DamageAppliedEvent` | Immutable observation event carrying completed result |
| `PreApplicationInterceptor` | Immutable interceptor contract `(id, priority, Handler)` evaluated in deterministic order before any adapter call; IDs use lowercase namespaced format |
| `PreApplicationDecision` | Immutable `allow()` or `veto(reason)` decision; allowed decisions carry no reason, vetoes require a non-blank reason |
| `DamagePreApplicationEvent` | Immutable pre-application snapshot carrying request and valid calculation; delivered only to registered interceptors, not published on the general EventBus |
| `CombatRegistration` | Closeable registration handle removing only its own registration |
| `ProfileReloadResult` | Success flag, active profile count, bounded error list |
| `DamageMitigationMode` | `PAPER_VANILLA`, `BYPASS_CUSTOM_MITIGATION`, `NEXUS_CUSTOM` |

Request validation in the `DamageRequest` constructor rejects null required fields, invalid IDs, non-finite/negative/oversized base damage, context maps above 32 entries, invalid context keys and non-finite or out-of-range context values. Context is restricted to `String -> Double` scalars (absolute value at most `1_000_000`). A null `profileId` selects `nexus:default`. `CriticalStrike` and `Penetration` validate all of their numeric inputs at construction (finite and in range; NaN, infinity, negative and out-of-range values are rejected). A null request `critical` inherits the profile critical configuration. `DamageRequest.simple(...)` helpers create default requests with no penetration and profile-inherited critical.

### API compatibility and migration

M2a extends four public records with new components: `DamageRequest` adds `penetration` and `critical`; `DamageProfile` adds `critical`; `DamageCalculation` adds `afterCritical`, `critical`, `effectiveArmor` and `effectiveResistance`; `DamageLimits` adds `minDamage` and `typeMinimums`. Their canonical record constructor signatures changed, so consumers must recompile against the updated `nexus-api`. Compatibility constructors preserve the previous argument shapes as overloads:

- `DamageRequest` retains the 10-argument constructor (no penetration, critical `null` = profile inheritance) and adds an 11-argument constructor (explicit penetration, critical `null`).
- `DamageProfile` retains the 4-argument constructor, which sets `CriticalStrike.DISABLED`.
- `DamageCalculation` retains the 8-argument constructor, which sets `afterCritical = afterMultiplicative`, disabled critical, and effective armor/resistance `0.0`.
- `DamageLimits` retains the 2-argument constructor `(maxDamage, typeCaps)`, which sets `minDamage = 0.0` and empty `typeMinimums`; the new canonical constructor is `(maxDamage, typeCaps, minDamage, typeMinimums)`.

New accessors are additive. Record `equals`/`hashCode`/`toString` include the new components. Existing profiles and requests that use the old shapes keep disabled critical, no penetration and a zero lower bound, so no default behaviour changes silently. PR #9 and PR #10 are merged into `main`; the API remains `0.1.0-SNAPSHOT` until released. Compatibility tests lock the old constructor shapes.

`CombatApi` thread and error contracts:

- `calculate(request)` is synchronous and pure. It uses immutable snapshots and returns a rejected `DamageCalculation` for unsupported damage types, unknown profiles, modifier exceptions/invalid output, invalid critical roll or engine shutdown. It never invokes pre-application interceptors, mutates entities or matches Paper state.
- `apply(request)` is asynchronous and returns a `CompletableFuture<DamageResult>` without blocking. It validates and calculates, publishes `DamageCalculationEvent`, rejects invalid/unsupported applications, then evaluates registered pre-application interceptors synchronously on the caller thread before any pending-capacity check or adapter call. Domain outcomes always complete the future with a `DamageResult`. The future completes exceptionally with `IllegalStateException` only when the engine is disabled (including shutdown during or after a pre-application decision) or a modifier/interceptor tries to submit recursive damage while its evaluation is active.
- Registration (damage types, modifiers and pre-application interceptors) fails after close, on duplicate IDs, ambiguous scopes or limit exhaustion; handles are idempotent. The interceptor registry is bounded by `CombatLimits.maxInterceptors` (default 64) and cleared on engine close.
- `reloadProfiles()` returns a future; a full queue fails with `RejectedExecutionException`, shutdown/not-started fails with `IllegalStateException`.

## Damage calculation pipeline

The calculation engine is pure Java: no Bukkit/Paper access, entity access, task scheduling, database I/O or world mutation.

1. Validate the request (already validated by construction), supported damage type and profile snapshot.
2. Resolve the effective critical configuration: non-null request `critical` overrides `profile.critical()` (including an explicit disabled override); null request `critical` inherits the profile.
3. Snapshot the modifier registry without holding locks during modifier evaluation.
4. Filter modifiers by scope in deterministic order: ascending integer `priority`, then operation class `ADDITIVE < MULTIPLICATIVE < MITIGATION`, then ascending namespaced `id`. Evaluated entries are recorded in this order in the trace.
5. Evaluate each modifier with a per-engine thread-local recursion guard. `TRUE` damage and `BYPASS_CUSTOM_MITIGATION` skip `MITIGATION`-stage modifiers (they are not evaluated or traced). Modifier exceptions or invalid output reject the calculation.
6. Apply additive, multiplicative, critical, mitigation/penetration and final lower/upper bounds in that exact order. Pre-application interceptors are not part of pure `calculate()`; `apply()` evaluates them after a valid calculation and supported-mode check and before pending-capacity or adapter work.
7. Arithmetic uses `double` and clamps every stage to `[0, 1_000_000]`; negative intermediate values become `0`. Non-finite arithmetic rejects the calculation.

Arithmetic rules:

- **Additive:** flat damage points. `additiveSum` is the sum of additive modifier values; `afterAdditive = clamp(base + additiveSum)`. Additive values must be finite and within `[-1_000_000, 1_000_000]`.
- **Multiplicative:** percentage change. Each value must be in `[-100, 100]`; its factor is `1 + value / 100`. Factors are multiplied (`multiplicativeFactor`); `afterMultiplicative = clamp(afterAdditive * multiplicativeFactor)`.
- **Critical:** runs after multiplicative modifiers and before mitigation, penetration and final bounds. See the critical-strike semantics below.
- **Mitigation modifiers:** fractional reductions. Each value must be in `[0, 1]`; its factor is `1 - value`. Factors are multiplied (`mitigationFactor`); the result is clamped before profile armor is applied.
- **Profile armor with penetration:** flat damage-point subtraction of `effectiveArmor`; `max(0, amount - effectiveArmor)`.
- **Resistance with penetration:** fraction in `[0, 1]`; `amount * (1 - effectiveResistance)`. `TRUE` damage cannot have a resistance entry and bypasses Nexus resistance.
- **Bounds:** effective lower bound is `lowerBound = max(profile.minDamage, typeMinimums.getOrDefault(type, 0.0))` and effective cap is `upperBound = min(profile.maxDamage, typeCaps.getOrDefault(type, 1_000_000.0))`. The final arithmetic stage is `bounded = min(max(afterMitigation, lowerBound), upperBound)` followed by `finalAmount = clamp(bounded)`. Lower bounds raise final damage only after mitigation/penetration; they never bypass a pre-application veto, Paper cancellation, `TARGET_UNAVAILABLE`, `TRUE` semantics or `BYPASS_CUSTOM_MITIGATION` semantics. Bounds apply to every mode, including `TRUE` and bypass, and after critical calculation.
- **Final bounds and zero:** lower then upper bounds are applied to the clamped `afterMitigation` value; `afterMitigation` in `DamageCalculation` stays the pre-bound mitigation output and `finalAmount = clamp(min(max(afterMitigation, lowerBound), upperBound))`. With the default lower bound of `0.0`, zero-damage results remain valid calculations; the Paper adapter treats zero calculated damage as `CANCELLED` without calling `damage()`.

### Critical-strike semantics

- **Configuration:** `CriticalStrike(enabled, chance, multiplier)` is opt-in. The built-in default and any profile without a `critical` section use `CriticalStrike.DISABLED` (`enabled=false`, chance `0.0`, multiplier `1.0`). A non-null request `critical` overrides the profile, including an explicit disabled override; a null request `critical` inherits the profile. Chance must be finite in `[0, 1]`; multiplier must be finite in `[1, 10]`. Values outside these ranges, NaN and infinity are rejected at construction or YAML validation.
- **Roll:** when enabled, the engine obtains a deterministic roll in `[0, 1)` from the immutable request. The canonical UTF-8 key is the pipe-separated sequence `requestId|targetId|sourceActorId-or-|sourceEntityId-or-|sourceModule-or-|damageTypeId|baseAmountBitsHex|profileId|mitigationMode|sorted context`, with placeholder `-` for absent source fields and each sorted context entry encoded as `key=valueBitsHex;`. The roll is the first 64 bits of `SHA-256(key)`, shifted right by 11 bits, multiplied by `2^-53`. It uses no shared random state, wall-clock time or process state, so identical requests produce identical rolls on every thread and JVM.
- **Trigger rule:** `triggered = enabled && roll < chance`. Chance `0.0` never triggers; chance `1.0` always triggers because the roll is strictly less than one. Multiplier `1.0` is valid and leaves the amount unchanged while recording a triggered critical. A disabled configuration never triggers and records `roll = null`; chance and multiplier are still recorded in the diagnostic result. An invalid roll (non-finite, outside `[0, 1)`, or an exception from the roll source) rejects the calculation.
- **Amount and ordering:** `afterCritical = triggered ? clamp(afterMultiplicative * multiplier) : afterMultiplicative`. The stage order is additive modifiers -> multiplicative modifiers -> critical -> mitigation/penetration -> bounds. Critical is not mitigation, so it applies to `TRUE` damage as well. Bounds are applied after the critical calculation.
- **Determinism and testing:** production uses package-private `DeterministicCriticalRollSource`; an internal `CriticalRollSource` seam and an engine test constructor inject fixed rolls for boundary tests. No nondeterministic randomness is used in unit tests.
- **Caller note:** because the roll is derived from the request, reusing the exact same request (including `requestId`) and snapshot produces the same critical outcome. Callers that want independent rolls per hit must use distinct request IDs or request data.

### Penetration semantics

- **Configuration:** `Penetration(armorPenetration, resistancePenetration)` is carried by every request (never null; default `Penetration.NONE`). Armor penetration is a flat damage-point value in `[0, 1_000_000]`; resistance penetration is a fraction in `[0, 1]`. NaN, infinity, negative and out-of-range values are rejected.
- **Effective mitigation:** during `NEXUS_CUSTOM` calculation only,
  `effectiveArmor = max(0, profile.armor - armorPenetration)` and
  `effectiveResistance = max(0, profile.resistance(damageType) - resistancePenetration)`.
  Profile armor is already in `[0, 1_000_000]` and resistance in `[0, 1]`, so effective values are clamped to those valid ranges. Penetration greater than the target value clamps to zero and never produces negative armor, negative resistance or negative damage.
- **Order in `NEXUS_CUSTOM`:** registered mitigation-stage modifiers are evaluated first into `mitigationFactor`; `mitigated = clamp(afterCritical * mitigationFactor)`; effective armor is subtracted with a zero floor: `afterArmor = max(0, mitigated - effectiveArmor)`; effective resistance is applied: `afterMitigation = clamp(afterArmor * (1 - effectiveResistance))`; final lower/upper bounds produce `finalAmount`.
- **Scope:** penetration reduces only profile armor and resistance in `NEXUS_CUSTOM` calculation. It does not reduce mitigation-stage modifiers, caps, Paper vanilla armor/potion effects, protection listeners or invulnerability. `PAPER_VANILLA` computes without profile armor/resistance and therefore ignores penetration (effective values are recorded as `0.0`). `BYPASS_CUSTOM_MITIGATION` skips all Nexus mitigation, including mitigation modifiers, profile armor/resistance and penetration. `TRUE` bypasses Nexus mitigation and penetration consistently in every mode (recorded effective values `0.0`) while keeping bounds and Paper's normal cancellation/target safety.
- **Finite non-negative guard:** every intermediate stage checks for non-finite values and rejects the calculation; all outputs are clamped to `[0, 1_000_000]`.

### Lower-bound semantics

- **Contract:** `DamageLimits(maxDamage, typeCaps, minDamage, typeMinimums)` stores a global cap and lower bound plus optional per-type caps and minimums. Every bound must be finite and in `[0, 1_000_000]`. `minDamage` must be at most `maxDamage`, and for every damage type present in `typeCaps` or `typeMinimums` the effective lower bound must be at most the effective cap. Violations throw `IllegalArgumentException` with messages `minDamage (...) must not exceed maxDamage (...)` or `effective lower bound for '<TYPE>' (...) must not exceed effective cap (...)`. The 2-argument constructor sets `minDamage = 0.0` and empty `typeMinimums`; `DamageLimits.defaults()` keeps a zero lower bound.
- **Effective values:** `minimumFor(type) = max(minDamage, typeMinimums.getOrDefault(type, 0.0))`; `capFor(type) = min(maxDamage, typeCaps.getOrDefault(type, 1_000_000.0))`. Bounds are applied after mitigation/penetration to the clamped `afterMitigation` value: `bounded = min(max(afterMitigation, lowerBound), upperBound)`, `finalAmount = clamp(bounded)`. `afterMitigation` remains the pre-bound mitigation output in `DamageCalculation`.
- **Interaction with other stages:** lower bounds raise final damage only; they never bypass a pre-application veto (`VETOED`), Paper event cancellation, invulnerability/no-event rejection, `TARGET_UNAVAILABLE`, `TRUE` mitigation bypass, `BYPASS_CUSTOM_MITIGATION` behavior or pre-application failure/elapsed-time limit. Bounds apply in every mitigation mode, including `TRUE`.
- **Zero preservation:** with the default `minDamage = 0.0` and no positive type minimum, zero damage remains valid and is not raised; the Paper adapter continues to treat zero calculated damage as `CANCELLED` without calling `damage()`.
- **YAML:** optional `limits.min-damage` (default `0.0`) and `limits.type-minimums` are parsed with the same strict type-key resolution as `type-caps`, including quoted `'true'`; conflicting bounds reject the whole profile snapshot and a failed reload keeps the last-known-good snapshot.

Mitigation mode semantics:

| Mode | Nexus modifier/critical stages | Nexus profile armor/resistance and penetration | Paper normal damage path |
|---|---|---|---|
| `PAPER_VANILLA` | Additive, multiplicative, critical, mitigation modifiers | Not applied by Nexus; penetration ignored (effective values `0.0`) | Always used; vanilla armor, potion effects, invulnerability and listeners still apply |
| `BYPASS_CUSTOM_MITIGATION` | Additive, multiplicative, critical; mitigation modifiers skipped | Not applied by Nexus; penetration ignored (effective values `0.0`) | Always used; does not bypass Paper cancellation, invulnerability or protection listeners |
| `NEXUS_CUSTOM` | Additive, multiplicative, critical, mitigation modifiers, then profile armor/resistance after penetration | Applied in pure calculation: mitigation modifiers, then effective armor subtraction, then effective resistance | Not used for apply; `apply()` rejects with `INVALID` |
| `TRUE` damage (any mode) | Additive, multiplicative, critical; mitigation modifiers skipped | Bypassed (profile armor/resistance and penetration ignored; effective values `0.0`) | Normal path used where mode supports apply; Paper cancellation, invulnerability and protection listeners still apply; bounds still apply |

In every mode, including `TRUE` and `BYPASS_CUSTOM_MITIGATION`, the final lower/upper bounds stage runs after the mode's mitigation/penetration outcome; lower bounds never override a pre-application veto, Paper cancellation or `TARGET_UNAVAILABLE`.

For `NEXUS_CUSTOM`, pure calculation computes `mitigated = clamp(afterCritical * mitigationFactor)`, `afterArmor = max(0, mitigated - effectiveArmor)`, `afterMitigation = clamp(afterArmor * (1 - effectiveResistance))`. `CombatApi.apply` rejects `NEXUS_CUSTOM` with status `INVALID` and reason `NEXUS_CUSTOM mitigation is calculation-only and cannot be applied`. M2a does not claim a safe Paper path that avoids duplicate vanilla armor/resistance.

Modifier scopes:

- `GLOBAL`: all requests; no scope key allowed.
- `SOURCE`: matches request `sourceActorId` or `sourceEntityId`; scope key must be canonical UUID text.
- `TARGET`: matches request `targetId`; canonical UUID text.
- `DAMAGE_TYPE`: matches request damage type ID; must reference a supported/registered damage type at registration time.

Recursive damage submission from a modifier evaluation is blocked: nested `calculate()` returns a rejected calculation with `Recursive damage submission is not allowed`; nested `apply()` returns a failed future with an `IllegalStateException` carrying the same message. Modifier evaluation runs without internal locks. Exceptions and invalid values fail closed with bounded reasons. The same recursion guard is active while pre-application interceptors run.

## Pre-application inspection and veto

- **Contracts:** `PreApplicationInterceptor(id, priority, Handler)` requires a lowercase namespaced ID matching the profile ID shape and a non-null handler. `Handler.inspect(DamagePreApplicationEvent)` receives an immutable `DamagePreApplicationEvent(request, calculation)` whose calculation must be valid and returns a `PreApplicationDecision`. `PreApplicationDecision.allow()` carries an empty reason; `PreApplicationDecision.veto(reason)` requires a non-blank reason. `DamagePreApplicationEvent` implements `NexusEvent` but is not published on the general EventBus; it is delivered only to registered interceptors.
- **Registration:** `CombatApi.registerPreApplicationInterceptor` returns a closeable, idempotent `CombatRegistration`. Duplicate interceptor IDs, registration after engine close and limit exhaustion fail explicitly; the registry is bounded by `CombatLimits.maxInterceptors` (default 64), exposes an immutable sorted snapshot, removes only its own registration on close, and is cleared on engine shutdown.
- **Ordering and invocation point:** interceptors are evaluated in ascending integer `priority`, then ascending namespaced `id`. The snapshot is taken for the application request. The first `veto` short-circuits evaluation; later interceptors are not called. Interception happens exactly once per accepted `apply()` attempt, synchronously on the `apply()` caller thread, after engine-active/recursion checks, valid calculation and supported-mode validation (`NEXUS_CUSTOM` rejects `INVALID` before interception), and before pending-capacity checks or any adapter/Paper invocation. Pure `calculate()` never invokes interceptors.
- **Veto result:** a veto completes the future with a `DamageResult` whose status is `VETOED`, calculation is the valid calculation, `eventAdjustedAmount` and `observedHealthDelta` are `null`, and reason is `Pre-application veto by '<id>': <reason>`. The target adapter is not called, so the target takes zero Paper damage events and zero health delta. `DamageAppliedEvent` is still published for the completed result. `VETOED` is distinct from Paper-layer `CANCELLED` and target `TARGET_UNAVAILABLE`.
- **Fail-safe outcomes:** a handler exception completes with `FAILED` and reason `Pre-application interceptor '<id>' failed: ...`; a `null` decision completes with `FAILED` and reason `Pre-application interceptor '<id>' did not return a decision`; a decision whose elapsed time exceeds `CombatApi.PRE_APPLICATION_DECISION_ELAPSED_LIMIT_MILLIS` (50 ms) when a handler returns completes with `FAILED` and reason `Pre-application decision exceeded the elapsed-time limit of 50 ms`. Interceptor failures never call the adapter and never retry.
- **Elapsed-time limit behavior (synchronous, non-preemptive):** this is an elapsed-time acceptance check, not a timeout. The clock starts with `System.nanoTime()` immediately before the first interceptor in the snapshot is evaluated and is checked before each interceptor and immediately after it returns. If a handler returns and the elapsed time is over 50 ms, evaluation ends with `FAILED` and no adapter call; remaining interceptors are not invoked. The engine cannot interrupt, cancel or stop a handler: if a handler blocks or never returns, the `apply()` caller thread stays blocked inside that handler and no future is returned. No wrapper thread or executor is used, no async interceptor work exists, and no scheduler thread waits on a future or latch from the engine.
- **Recursion and shutdown:** nested `calculate()` from a handler returns a rejected calculation with `Recursive damage submission is not allowed`; nested `apply()` returns a failed future with `IllegalStateException` carrying the same message. If the engine shuts down during or after a decision (including after the loop), `apply()` completes exceptionally with `IllegalStateException("NexusCombat is disabled")` and no adapter call is made.

## Result and Paper application semantics

`DamageResult` never reports calculated damage as actual damage. It keeps the calculation, event-adjusted amount and measured health delta separate:

- **`INVALID`:** calculation rejected (unknown profile, unsupported type, modifier failure, invalid critical roll, recursive calculation) or an unsupported application mode (`NEXUS_CUSTOM`). The adapter is not called and pre-application interceptors are not invoked.
- **`VETOED`:** a registered pre-application interceptor vetoed the request. `eventAdjustedAmount` and `observedHealthDelta` are null, the adapter is not called, and no Paper damage event or health loss occurs; this status is distinct from `CANCELLED` and `TARGET_UNAVAILABLE`.
- **Capacity rejection (`FAILED`):** when `maxPendingApplications` is reached, `apply()` completes with `FAILED` and reason `Pending damage application limit reached (maximum N)`. No adapter call is made and work is not silently queued.
- **`TARGET_UNAVAILABLE`:** target UUID is missing, invalid, dead, not `Damageable`, or its entity scheduler is retired; measured and event values are null.
- **`CANCELLED`:** Paper-level cancellation or decline only (never a Nexus veto): Paper's `EntityDamageEvent` was observed as cancelled (`reason`: `Paper damage event was cancelled`), zero calculated damage was declined without calling `damage()` (`Calculated damage is zero; no damage was applied`), or no event was observed and no valid health loss was measured (`Paper did not fire a damage event and no health loss was observed (invulnerability frame or other rejection)`). `eventAdjustedAmount` is null; measured health delta is retained when readable (often `0.0`). Paper does not expose a reliable invulnerability/rejection flag; the last reason states possibilities and does not claim to distinguish them.
- **`APPLIED`:** an observed non-cancelled correlated event supplies a finite non-negative `eventAdjustedAmount` from `EntityDamageEvent.getFinalDamage()` (after listener and vanilla event modifications); or, when no event was observed but measured health loss is positive, `eventAdjustedAmount` is null. `observedHealthDelta` is `health before - health after` when both reads are valid, otherwise null. The target may still lose less health than calculated due to absorption, armor, invulnerability frames or other listeners.
- **`FAILED`:** adapter scheduling/application failure, ambiguous event attribution (`Paper damage event attribution was ambiguous; event outcome was not attributed`, with `eventAdjustedAmount` null and measured health delta retained when readable), adapter returned no result or no cancellation handle, pending application rejected at capacity, or plugin shutdown completed a pending request with reason `NexusCombat is disabled`. A pre-application interceptor exception, `null` decision or elapsed-time limit failure also completes `FAILED` with null event/health observations and never calls the adapter; shutdown during or after a pre-application decision completes the future exceptionally with `IllegalStateException("NexusCombat is disabled")`.

For `apply()`, the order is: engine closed/recursion check -> pure calculation and `DamageCalculationEvent` -> invalid/mode rejection -> pre-application interceptor evaluation -> pending-capacity reservation -> target adapter. All intermediate engine stages before the adapter are synchronous on the caller thread. The adapter flow below runs only after any pre-application interceptors allow; veto/failure/elapsed-time-limit paths never enter it.

Paper adapter flow (`PaperCombatTargetAdapter`):

1. `apply()` may be called from any thread. It registers a pending application and schedules a global-region scheduler task. Each application gets a unique correlation UUID (`new UUID(0x4E45585553434F4DL, monotonic sequence)`) used only for event correlation. It returns a cancellation handle immediately. Synchronized `PaperApplication` state enforces at-most-once transitions: `entityScheduled`, `damageDispatched`, `cancelled`, `finished`; `finish()` is a no-op after cancel and `cancel()` is a no-op after finish, so cancellation and completion cannot both complete or dispatch work.
2. The global-region task resolves the UUID with `Server#getEntity(UUID)`, checks `isValid()`, `isDead()` and `instanceof Damageable`, then calls `beginEntitySchedule()` (at most once) and schedules an entity-scheduler task and registers a retirement callback. Stopped applications do not schedule further work; late task handles are cancelled if the application stopped.
3. The entity-scheduler task checks stopped state, calls `beginDamageDispatch()` (at most once), re-checks validity, reads health before damage, creates `DamageSource.builder(org.bukkit.damage.DamageType.GENERIC)` with `withDamageContext` setting the Adventure pointer `Pointer.pointer(UUID.class, Key.key("nexus", "combat_application"))` to the correlation UUID, installs a thread-local `DamageEventCapture`, and calls `Damageable.damage(amount, damageSource)` exactly once. After the call it removes the capture, measures health delta and resolves the captured event.
4. A `MONITOR`-priority `EntityDamageEvent` listener with `ignoreCancelled = false` only observes events while a thread-local capture is active. It reads target UUID, event cancellation, `getFinalDamage()` and the correlation pointer from the damage source context, and passes them to `DamageEventCapture.observe`, which ignores other entities. It never mutates or cancels the event and swallows observation exceptions so Paper damage handling is unaffected. External listeners at earlier priorities may modify or cancel the damage.
5. `DamageEventCapture` resolves attribution: exactly one correlated event is `EXACT` (uncorrelated nested events are ignored when an exact match exists); more than one correlated event is `AMBIGUOUS`; with no correlated event, exactly one uncorrelated target event is `FALLBACK_UNCORRELATED` (only for a server that strips the pointer); more than one uncorrelated target event is `AMBIGUOUS`; none is `NONE`.
6. Outcome mapping: a matched cancelled observation maps to `CANCELLED`; a matched non-cancelled observation maps to `APPLIED` with its safe finite non-negative `finalDamage` as `eventAdjustedAmount`; `AMBIGUOUS` maps to `FAILED` with no event attribution and retains only the measured health delta; `NONE` with positive health delta maps to `APPLIED` with null event amount; `NONE` with no positive health delta maps to `CANCELLED` with the honest no-event/no-health-loss reason. Cancellation or shutdown never triggers a retry or second damage call.

The adapter never uses deprecated `EntityDamageEvent.DamageModifier`, never blocks a server/entity thread with `.get()`/`.join()`, never sleeps, never accesses Bukkit entities from arbitrary worker threads, and never duplicates vanilla and custom mitigation. It re-checks the entity after scheduling so removal between submission and execution yields `TARGET_UNAVAILABLE`. Nested same-entity events are verified on Paper 26.3-277: a nested damage call during a listener produced two events, and the outer application reported only its correlated outer event (`outerFinal=10.0`, `nestedFinal=3.0`, result `eventAdjustedAmount=10.0`) with measured health delta `13.0` reflecting both actual hits.

## Events

`DamageCalculationEvent` and `DamageAppliedEvent` use the existing NexusCore `EventBus` as immutable observation records; there are no mutable or cancellable engine events. Pre-application inspection/veto uses the typed immutable interceptor contract above and `DamagePreApplicationEvent` is not published on the general EventBus. Paper damage cancellation remains a separate Paper-layer outcome (`CANCELLED`).

- `DamageCalculationEvent(request, calculation)` is published synchronously on the caller thread for every `calculate()` call and every accepted `apply()` attempt while the engine is active (including invalid, unsupported, pre-application veto/failure/elapsed-time-limit and capacity outcomes). Calls rejected because the engine is disabled or because of recursive modifier/interceptor submission do not publish events. For `apply()`, it is published after calculation and before pre-application interception.
- `DamageAppliedEvent(result)` is published synchronously on whichever thread completes the application: the caller thread for synchronous `INVALID`, capacity, pre-application veto/failure/elapsed-time-limit and adapter-rejection results, the Paper entity/region thread for normal Paper completion, or the closing thread during engine/plugin shutdown. It is published for every completed outcome, including `INVALID`, `VETOED`, interceptor failures/elapsed-time-limit failures, capacity failures, ambiguous failures and shutdown failures. Shutdown-during-decision and recursive-submission failures complete the future exceptionally without a `DamageResult` and therefore without `DamageAppliedEvent`.
- `DamagePreApplicationEvent(request, calculation)` is not published through `EventBus`; it is passed only to registered `PreApplicationInterceptor` handlers during `apply()`. It is immutable and carries no live entity references.

Event publication failures (for example a closed or failing bus) are logged as warnings and do not change calculation or application results. Event subscriptions are closeable through NexusCore `Subscription`. Observation events never call `apply()` or `damage()` themselves, so listening to events cannot cause a second application.

## Threading guarantees

- **Calculation:** synchronous on the calling thread; lock-free snapshot reads and no lock held while invoking modifiers; pre-application interceptors are not invoked. Safe from any thread.
- **Application:** `apply()` performs calculation and any registered pre-application interceptor decisions synchronously on the caller thread, then returns a future without blocking; no Bukkit entity access occurs on the caller thread. Interceptors must not block, sleep, wait on async work or perform Paper entity/world work. Entity lookup/validation/scheduling use Paper's global-region scheduler, and damage/health work uses the target entity scheduler (`Entity#getScheduler()`). Completion callbacks run on the completing thread (entity/region thread for Paper completion).
- **Profile I/O:** parsing and file reads run on one engine-owned daemon worker (`NexusCombat-Profiles`) with a bounded queue (`maxQueuedProfileTasks`, default 16). Initial load and reloads run FIFO; the Paper server thread never performs profile file I/O. Reload snapshots publish atomically under a short state lock; calculations already in progress keep their immutable snapshot.
- **Callbacks:** callers, interceptor handlers and event listeners must not block, sleep or perform entity/world work off-thread. Schedule Paper work with the correct scheduler from async callbacks. Do not wait on asynchronous interceptor work; interceptors run synchronously on the caller thread. The 50 ms elapsed-time limit is checked before/after each interceptor returns and cannot interrupt a handler that blocks or never returns, so a slow handler stalls the caller.
- **Shutdown:** idempotent. Service is unregistered first by the module, then pending applications have handles cancelled and futures completed `FAILED`, the Paper adapter cancels active tasks and unregisters its listener, the profile executor drains up to 1 second then cancels remaining work and interrupts its worker, custom registries (including pre-application interceptors) are cleared and profiles reset to `nexus:default`. A pre-application decision in progress or evaluated after shutdown completes its future exceptionally with `IllegalStateException("NexusCombat is disabled")`; pending applications complete `FAILED` with reason `NexusCombat is disabled`; shutdown never triggers a retry or second damage call.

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
  min-damage: 0.0
  max-damage: 100000.0
  type-minimums:
    fire: 0.0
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
- `limits`: optional mapping with `min-damage` (default `0.0`, range `[0, 1_000_000]`), `max-damage` (default `1_000_000.0`, range `[0, 1_000_000]`), optional `type-minimums` mapping damage type keys to lower bounds in `[0, 1_000_000]`, and optional `type-caps` mapping damage type keys to caps in `[0, 1_000_000]`. Keys in `type-minimums` and `type-caps` are normalized by trimming surrounding whitespace and converting to lowercase (`Locale.ROOT`) before damage-type resolution; if two keys in the same mapping resolve to the same `DamageType`, the profile is rejected with an explicit error such as `limits.type-caps.FIRE: duplicate key for damage type 'FIRE' (already defined by 'fire')`. Bounds must satisfy `min-damage <= max-damage` and, for every type present in `type-minimums` or `type-caps`, effective lower bound `max(min-damage, type minimum or 0)` must be at most effective cap `min(max-damage, type cap or 1_000_000)`; conflicts reject the profile with a `limits: ...` error.
- `critical`: optional mapping for the profile critical-strike configuration. If absent, the profile uses `CriticalStrike.DISABLED` and existing behaviour is unchanged. When present, `enabled` is a required boolean; `chance` is optional finite number in `[0, 1]` defaulting to `0.0`; `multiplier` is optional finite number in `[1, 10]` defaulting to `1.0`. Unknown fields, duplicate keys, non-string keys, non-boolean `enabled` and non-finite or out-of-range numbers reject the whole profile snapshot. A request's non-null `critical` overrides the profile value, including explicit disable.

Damage type keys are lowercase built-ins (`physical`, `fire`, `ice`, `lightning`, `poison`, `arcane`) or registered custom namespaced IDs (`namespace:key`). In `type-caps` and `type-minimums`, keys are normalized by trimming surrounding whitespace and converting to lowercase (`Locale.ROOT`), so `FIRE`, `Fire` and `fire` all resolve to `FIRE`, quoted `'TRUE'`/`'True'`/`'true'` resolve to `TRUE`, and `Example:Void` resolves to the registered `example:void`; duplicate keys that resolve to the same `DamageType` within one mapping reject the profile with a clear error. Keys in `resistances` are not normalized and must be lowercase built-ins or registered custom IDs. `true` (for example quote it as `'true'` in `type-caps` or `type-minimums`) is allowed for caps and minimums but rejected for resistances. Unquoted YAML `true` is parsed as a boolean key and rejected as a non-string field name; quote it.

Strict validation rejects unknown fields, duplicate YAML keys, normalized duplicate keys in `type-caps`/`type-minimums`, non-string keys, non-mapping roots, multiple documents, empty/malformed YAML, invalid IDs, non-finite numbers (`.nan`, `.inf`), out-of-range numbers, unsupported damage types, TRUE resistances, duplicate profile IDs across files, tags/object construction attempts, conflicting lower/upper bounds and files exceeding bounds. YAML is parsed into plain map/list/scalar values with SnakeYAML Engine; no scripts, expressions, reflection or arbitrary Java execution are allowed.

Reload is atomic: any error rejects the whole candidate snapshot and reports bounded file/field errors (`file: field: message`), keeping the last-known-good snapshot and its count. Lower-bound conflicts follow the same all-or-nothing rule: a failed reload keeps the last-known-good bounds and profile count. A failed initial load keeps only `nexus:default`. The profile directory is created if absent. Successful reload publishes a new immutable snapshot; valid profile files are limited to `maxProfiles - 1` because the built-in default counts toward the profile limit.

## Resource and concurrency limits (M2a defaults)

| Limit | Default |
|---|---|
| Active modifiers | 256 |
| Pre-application interceptors | 64 |
| Pre-application decision elapsed-time limit (acceptance check before/after handler return, not a timeout or preemptive interrupt) | 50 ms (`CombatApi.PRE_APPLICATION_DECISION_ELAPSED_LIMIT_MILLIS`) |
| Damage types (including 7 built-ins) | 64 |
| Profiles (including built-in default) | 64 |
| Pending damage applications | 128 |
| `.yml` profile files (configured cap; effective cap with 64 profiles including default is 63) | 64 |
| Profile file bytes | 65,536 |
| YAML code points per file | 65,536 |
| YAML collection aliases per file | 20 |
| Queued profile tasks | 16 |
| Scalar context entries per request | 32 |
| Base/final damage, context value and global/per-type bound magnitude | `1_000_000.0` |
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

Executed results (M2a acceptance branch `feature/m2-combat-acceptance`; Java 25.0.5.1+2; follow-up 2026-12-23; CI re-run 2026-12-24):

- `./gradlew clean build --no-daemon --console=plain` — `BUILD SUCCESSFUL`. Totals: 28 `nexus-common` + 47 `nexus-core` + 37 `nexus-skills` + 132 `nexus-combat` = **244 tests passed**, 0 failed/errored/skipped.
- `./gradlew :nexus-combat:test --rerun-tasks --no-daemon --console=plain` — `BUILD SUCCESSFUL`; all 132 `nexus-combat` tests passed (0 failed/errored/skipped).
- CI: GitHub Actions workflow `CI` run [51550957493](https://github.com/zuyanh445/Nexus-ecosystem/actions/runs/51550957493) completed `success` on PR #10 pre-merge head `41ac8d6` (2026-12-24), and run [52125524512](https://github.com/zuyanh445/Nexus-ecosystem/actions/runs/52125524512) completed `success` on `main` merge commit `04460c9` (2026-12-27).
- `nexus-combat` 132 tests cover the M2.1 baseline, M2a critical-strike/penetration/correlation/double-application tests, and the 2026-12-23 follow-up:
  - `PreApplicationInterceptorTest` (14 tests): no interceptor; allow decision with immutable event and ordering before adapter; veto `VETOED` with no adapter call; multiple-interceptor ordering and first-veto short-circuit; all-allow ordering; handler exception `FAILED`; slow handler returning after 120 ms `FAILED` with exact elapsed-time-limit reason and no adapter call; blocked handler proving the `apply()` caller thread and future stay blocked past 50 ms until the handler returns, then fail closed with no adapter call or duplicate application; `null` decision `FAILED`; re-entrant `calculate`/`apply` blocked; engine shutdown during decision completes exceptionally with `NexusCombat is disabled`; distinction from `CANCELLED` and `TARGET_UNAVAILABLE`; registration validation, limit exhaustion and close; contract validation.
  - `LowerBoundsTest` (12 tests): defaults/legacy 2-argument limits and zero behavior; missing YAML `min-damage`/`type-minimums` unchanged; zero lower bound keeps zero damage possible (`afterMitigation=50.0`, `final=0.0` for a zeroed layered profile); positive lower bound raises only the final stage after mitigation; per-type minimums/caps across modes including `TRUE` and bypass; equal bounds accepted and conflicting bounds rejected; invalid contracts (negative, NaN, infinity, over-maximum, type conflicts); critical + penetration + mitigation + cap interaction with a layered profile; lower bound does not bypass veto, cancellation or unavailable targets; loader invalid lower-bound cases; valid loader with quoted `'true'`; invalid reload keeps last-known-good and valid reload updates bounds. `CombatProfileLoaderTest` also covers normalized `type-caps`/`type-minimums` keys (case, surrounding whitespace, quoted `'True'`/`'TRUE'`, registered custom IDs) and rejects duplicate keys that resolve to the same damage type with a clear `duplicate key for damage type '<TYPE>' (already defined by '<key>')` error.
- JAR: `nexus-combat/build/libs/nexus-combat-0.1.0-SNAPSHOT.jar` (413,086 bytes, 307 entries, 252 classes): 0 `io/github/zuyanh445/nexus/api/` classes, 0 unrelocated `org/snakeyaml/` entries, 255 entries under relocated `io/github/zuyanh445/nexus/combat/libs/snakeyaml/`, 0 Paper/Bukkit/SLF4J classes, 4 `META-INF/third-party/` entries, expanded `paper-plugin.yml` (`NexusCombat`, `api-version: '26.3'`, `NexusCore` dependency `load: BEFORE`, `required: true`, `join-classpath: true`) and `nexus-module.yml` (`schema-version: 1`, `id: nexus-combat`, `version: 0.1.0-SNAPSHOT`, `nexus-api: '>=0.1.0 <0.2.0'`, requires `nexus-core`). Offline validation of both `nexus-core` and `nexus-combat` descriptors with `ModuleMetadataParser`/`ModuleDependencyValidator` against API `0.1.0` returned `VALIDATION_ERRORS=[]`. `nexus-core` JAR (12,874,347 bytes, 590 entries) contains the 26 combat API classes (plus 1 `NexusApi` and 1 `SkillsApi`); `nexus-api` JAR contains the same 26 combat classes.
- Staging on head `41ac8d6` with disposable local Paper `26.3-277` (`26.3.build.277-stable`, SHA-256 `7b1ede07...c425`) with Java `25.0.5.1+2`, bound to `127.0.0.1:25599`, with NexusCore, NexusCombat, `staging.yml`, `floor.yml` (`min-damage: 6.0`, `max-damage: 100.0`) and a temporary external probe plugin (not committed): service `nexus:combat` resolved with `CombatApi` class origin `nexus-core-0.1.0-SNAPSHOT.jar`, 7 built-in types and 3 profiles loaded (`nexus:default`, `nexus:floor`, `nexus:staging`), default critical disabled, `STAGING PROBE COMPLETE failures=0 ok=60`, exit code 0, no errors. Evidence:
  - Critical/penetration/lower-bound calculations: profile `nexus:staging` armor 20.0, fire resistance 0.5, critical enabled chance 1.0 multiplier 2.0; profile `nexus:floor` `min-damage 6.0`, `max-damage 100.0`. Request `fire` base 100.0 with no penetration: `afterCritical=200.0`, roll `0.584251243027531`, effective armor 20.0/resistance 0.5, `afterMitigation=90.0`, `final=90.0`; repeated identical request produced the same roll. Partial penetration armor 8.0 / resistance 0.2 produced roll `0.7619039488942`, effective 12.0/0.3, final 131.6; full penetration produced roll `0.32000829845092094`, effective 0.0/0.0, final 200.0; explicit request critical disabled overrode the profile (`afterCritical=100.0`, roll null, final 40.0); `TRUE` damage with critical enabled produced roll `0.41684145729551314`, effective armor/resistance 0.0, final 200.0. Lower-bound calculations on `nexus:floor`: request 2.0 -> `afterMitigation=2.0`, `final=6.0`; zero request -> `afterMitigation=0.0`, `final=6.0`; request 50.0 -> `final=50.0`; request 500.0 -> `afterMitigation=500.0`, `final=100.0`; `TRUE` and bypass lower-bound requests produced `final=6.0`; default profile zero request produced `final=0.0`. `NEXUS_CUSTOM` apply remained rejected `INVALID` with reason `NEXUS_CUSTOM mitigation is calculation-only and cannot be applied`.
  - Paper application: normal Zombie apply `APPLIED` calculated 5.0 / eventAdjusted 5.0 / healthDelta 5.0 (health 20.0 -> 15.0, 1 event added). Listener modification to 3.0: `APPLIED` calculated 10.0 / eventAdjusted 3.0 / healthDelta 3.0 (health 20.0 -> 17.0, 1 event). Listener cancellation: `CANCELLED` calculated 10.0 / eventAdjusted null / healthDelta 0.0, reason `Paper damage event was cancelled`, health 20.0 -> 20.0, 1 event observed. Missing target, non-damageable item and target removed during scheduling all returned `TARGET_UNAVAILABLE` with 0 events for the item/removed cases. Invulnerability frame: first request `APPLIED` calculated/eventAdjusted/healthDelta 2.0 (health 20.0 -> 18.0, 1 event); immediate second request `CANCELLED` calculated 2.0 / eventAdjusted null / healthDelta 0.0, 0 damage events added, reason `Paper did not fire a damage event and no health loss was observed (invulnerability frame or other rejection)`, health 18.0 -> 18.0; third request after a 20-tick (~1 s) wait `APPLIED` calculated/eventAdjusted/healthDelta 2.0 (health 18.0 -> 16.0, 1 event).
  - Nested same-entity correlation: outer request calculated 10.0; during a listener a nested 3.0 damage call fired for the same entity. Two events were observed (`events=2 finals=[10.0, 3.0]`); the outer result was `APPLIED` with calculated 10.0, eventAdjusted 10.0, healthDelta 13.0 (health 20.0 -> 7.0), proving the outer result reported its correlated event and not the nested event, and only one outer damage application occurred.
  - Pre-application interceptor allow: with `nexus:floor` active, allow interceptor invocation count exactly 1 and apply result `APPLIED` calculated 6.0 / eventAdjusted 6.0 / healthDelta 6.0 (health 20.0 -> 14.0, 1 event).
  - Pre-application veto: veto interceptor on a `nexus:floor` request (final 6.0) returned `VETOED`, `eventAdjustedAmount=null`, `observedHealthDelta=null`, reason `Pre-application veto by 'nexus:probe-veto': staging veto`, calculation kept `final=6.0`, target health stayed 20.0 -> 20.0 (`delta=0.0`), **Paper `EntityDamageEvent` count delta = 0**, and interceptor invocation count = 1. No adapter/Paper damage call occurred; `VETOED` was reported separately from `CANCELLED` and `TARGET_UNAVAILABLE`.
  - Atomic reload: before invalid reload `nexus:floor` calculation final was 6.0. Adding `broken.yml` with `limits: min-damage 200.0`, `max-damage 100.0` failed with `success=false`, count 3, error `broken.yml: limits: minDamage (200.0) must not exceed maxDamage (100.0)`, and final stayed 6.0 (last-known-good). A valid updated `floor.yml` with `min-damage: 9.0`, `max-damage: 100.0` reloaded `success=true` with 3 profiles and calculation final 9.0.
  - Event observation and shutdown: probe recorded 16 direct `calculate()` calls and 14 accepted `apply()` calls, 30 `DamageCalculationEvent`s (16 + 14) and 14 `DamageAppliedEvent`s, matching calls exactly (no duplicate application from event observation). A pending application submitted on the server thread returned `done=false`; during plugin disable the pending future completed `FAILED` with reason `NexusCombat is disabled`, calculation 4.0, eventAdjusted null, healthDelta null; log showed `NexusCombat disabled.`, `NexusCore runtime stopped cleanly`, `NexusCore disabled.`; a shutdown hook confirmed `service_present_after_shutdown=false`; exit code 0 and no errors. Details are in [DEVELOPMENT_LOG.md](../development/DEVELOPMENT_LOG.md).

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
- Pre-application interceptors are synchronous on the `apply()` caller thread; handlers must not block or perform Paper work off-thread. The 50 ms value is an elapsed-time acceptance limit checked with `System.nanoTime()` before and after each interceptor returns; it is not a timeout and cannot interrupt or stop a handler. A handler that blocks past 50 ms or never returns keeps the caller thread blocked (potentially a Paper scheduler thread); no future is returned until it returns, and on return after 50 ms the result is `FAILED` with no adapter call. No scheduler waits on asynchronous interceptor work and no async interceptor ordering exists.
- A lower bound raises final damage only after mitigation/penetration; it never overrides a veto, Paper cancellation/invulnerability/`TARGET_UNAVAILABLE`, or `TRUE`/bypass semantics. Bounds are profile-global and optional per-type only. `VETOED` and interceptor failures/elapsed-time-limit failures are distinct from Paper cancellation; shutdown during or after a pre-application decision completes the future exceptionally (`IllegalStateException`), so callers must handle exceptional completion as well as `DamageResult` statuses.
- Public record canonical constructor signatures changed in M2a (including `DamageLimits`, now 4 arguments); old constructor call shapes remain as compatibility overloads and consumers must recompile. Lower bounds exist only as profile-global `min-damage` and per-type `type-minimums`/`type-caps`; there is no per-source or per-target bound, runtime bound API, item/stat integration, database persistence of profiles or stats, commands/permissions, real player connection in staging, MythicMobs/MMOItems integration or production deployment. The staging probe was temporary and is not committed.
- NexusMobs is Planned and not implemented in this milestone.
