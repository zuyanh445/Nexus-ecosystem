# NexusCombat Specification

**Status: Implemented (M2.1 foundation, 2026-12-20). NexusMobs remains Planned.**

NexusCombat is the shared damage calculation and Paper damage application service for Nexus gameplay modules. It runs without MythicMobs, MMOItems, NexusMobs or NexusSkills. Public contracts are Paper-free and live in `nexus-api`; the deployable implementation is the separate `nexus-combat` Paper plugin JAR.

- Module ID: `nexus-combat`
- Version: `0.1.0-SNAPSHOT` (M2.1)
- Public API: `io.github.zuyanh445.nexus.api.combat` in `nexus-api`; API version `0.1.0`
- Implementation package: `io.github.zuyanh445.nexus.combat`
- Service key: `CombatApi.SERVICE_KEY` = `nexus:combat`
- Module metadata: `nexus-api: '>=0.1.0 <0.2.0'`, requires `nexus-core`
- Paper dependency: `NexusCore` with `load: BEFORE`, `required: true`, `join-classpath: true`
- Data directory: `plugins/NexusCombat/`; profiles are loaded from `plugins/NexusCombat/profiles/*.yml`

**ADR status:** `ADR-003-m2-combat-pipeline-and-gameplay-boundaries.md` remains **Proposed**. Its M2.1 implementation adjustments and unresolved decisions are recorded in that ADR. A separate older ADR (`ADR-003-m2-combat-mobs-foundation.md`, added by PR #6) says "Accepted for M2 implementation"; that discrepancy is reported in the ADR notes and is not treated as acceptance of the pipeline ADR. NexusMobs is not implemented.

## Public API (`nexus-api`)

All public values are immutable Java records/enums/contracts with no Bukkit, Paper, World, Location or live entity references.

| Type | Purpose |
|---|---|
| `CombatApi` | Service contract: `calculate`, `apply`, `damageTypes`, `profiles`, `profile`, `registerDamageType`, `registerModifier`, `reloadProfiles` |
| `DamageRequest` | Request ID, optional source actor/entity UUID, optional namespaced source module, target UUID, `DamageType`, base amount, profile ID, scalar context, mitigation mode |
| `DamageType` | Built-ins `PHYSICAL`, `FIRE`, `ICE`, `LIGHTNING`, `POISON`, `ARCANE`, `TRUE`; validated custom types use lowercase namespaced IDs (`namespace:key`) |
| `DamageModifier` | Namespaced ID, integer priority, explicit scope (`GLOBAL`, `SOURCE`, `TARGET`, `DAMAGE_TYPE`), scope key, operation (`ADDITIVE`, `MULTIPLICATIVE`, `MITIGATION`) and value evaluator |
| `DamageProfile` | Profile ID, flat armor, per-type resistance fractions `[0,1]`, `DamageLimits`; built-in `nexus:default` |
| `DamageLimits` | Global `maxDamage` and optional per-type caps; effective cap is the smallest applicable cap |
| `DamageTraceEntry` | One ordered modifier evaluation entry |
| `DamageCalculation` | `CALCULATED` or `REJECTED`; requested, after-additive, after-multiplicative, after-mitigation and final amounts; ordered trace; reason |
| `DamageResult` | `APPLIED`, `CANCELLED`, `INVALID`, `TARGET_UNAVAILABLE` or `FAILED`; request, calculation, observed `eventAdjustedAmount`, measured `observedHealthDelta`, reason |
| `DamageCalculationEvent` | Immutable observation event carrying request and calculation |
| `DamageAppliedEvent` | Immutable observation event carrying completed result |
| `CombatRegistration` | Closeable registration handle removing only its own registration |
| `ProfileReloadResult` | Success flag, active profile count, bounded error list |
| `DamageMitigationMode` | `PAPER_VANILLA`, `BYPASS_CUSTOM_MITIGATION`, `NEXUS_CUSTOM` |

Request validation in the `DamageRequest` constructor rejects null required fields, invalid IDs, non-finite/negative/oversized base damage, context maps above 32 entries, invalid context keys and non-finite or out-of-range context values. Context is restricted to `String -> Double` scalars (absolute value at most `1_000_000`). A null `profileId` selects `nexus:default`. `DamageRequest.simple(...)` helpers create default requests.

`CombatApi` thread and error contracts:

- `calculate(request)` is synchronous and pure. It uses immutable snapshots and returns a rejected `DamageCalculation` for unsupported damage types, unknown profiles, modifier exceptions/invalid output or engine shutdown. It never mutates entities or matches Paper state.
- `apply(request)` is asynchronous and returns `CompletableFuture<DamageResult>` without blocking. Domain outcomes always complete the future with a `DamageResult`. The future completes exceptionally with `IllegalStateException` only when the engine is disabled or a modifier tries to submit recursive damage.
- Registration fails after close, on duplicate IDs, ambiguous scopes or limit exhaustion; handles are idempotent.
- `reloadProfiles()` returns a future; a full queue fails with `RejectedExecutionException`, shutdown/not-started fails with `IllegalStateException`.

## Damage calculation pipeline

The calculation engine is pure Java: no Bukkit/Paper access, entity access, task scheduling, database I/O or world mutation.

1. Validate the request (already validated by construction), supported damage type and profile snapshot.
2. Snapshot the modifier registry without holding locks during modifier evaluation.
3. Filter modifiers by scope in deterministic order: ascending integer `priority`, then operation class `ADDITIVE < MULTIPLICATIVE < MITIGATION`, then ascending namespaced `id`. Evaluated entries are recorded in this order in the trace.
4. Evaluate each modifier with a per-engine thread-local recursion guard. `TRUE` damage and `BYPASS_CUSTOM_MITIGATION` skip `MITIGATION`-stage modifiers (they are not evaluated or traced). Modifier exceptions or invalid output reject the calculation.
5. Arithmetic uses `double` and clamps every stage to `[0, 1_000_000]`; negative intermediate values become `0`. Non-finite arithmetic rejects the calculation.

Arithmetic rules:

- **Additive:** flat damage points. `additiveSum` is the sum of additive modifier values; `afterAdditive = clamp(base + additiveSum)`. Additive values must be finite and within `[-1_000_000, 1_000_000]`.
- **Multiplicative:** percentage change. Each value must be in `[-100, 100]`; its factor is `1 + value / 100`. Factors are multiplied (`multiplicativeFactor`); `afterMultiplicative = clamp(afterAdditive * multiplicativeFactor)`.
- **Mitigation modifiers:** fractional reductions. Each value must be in `[0, 1]`; its factor is `1 - value`. Factors are multiplied (`mitigationFactor`); the result is clamped before profile armor is applied.
- **Profile armor:** flat damage-point subtraction `max(0, amount - armor)`.
- **Resistance:** fraction in `[0, 1]`; `amount * (1 - resistance)`. `TRUE` damage cannot have a resistance entry.
- **Caps:** `finalAmount = min(afterMitigation, min(profile max-damage, per-type cap if present))`, clamped to `[0, 1_000_000]`. Caps never increase damage and apply to every mode, including `TRUE`.
- **Final caps/amounts:** `afterMitigation` is clamped to upper and lower bounds (`clamp`), caps use `min`, and `finalAmount = clamp(capped)`. Zero-damage results are valid calculations; the Paper adapter treats zero calculated damage as `CANCELLED` without calling `damage()`.

Mitigation mode semantics:

| Mode | Nexus modifier stages | Nexus profile armor/resistance | Paper normal damage path |
|---|---|---|---|
| `PAPER_VANILLA` | Additive, multiplicative, mitigation modifiers | Not applied by Nexus | Always used; vanilla armor, potion effects, invulnerability and listeners still apply |
| `BYPASS_CUSTOM_MITIGATION` | Additive, multiplicative only (mitigation modifiers skipped) | Not applied by Nexus | Always used; does not bypass Paper cancellation, invulnerability or protection listeners |
| `NEXUS_CUSTOM` | Additive, multiplicative, mitigation modifiers | Applied in pure calculation: mitigation modifiers, then armor subtraction, then resistance fraction | Not used for apply; `apply()` rejects with `INVALID` |

`TRUE` damage bypasses all Nexus mitigation (profile armor/resistance and mitigation modifiers) in every mode, but keeps caps, Paper cancellation, target availability checks, protection listeners and server safety rules.

For `NEXUS_CUSTOM`, pure calculation computes `mitigated = clamp(afterMultiplicative * mitigationFactor)`, `afterArmor = max(0, mitigated - armor)`, `afterResistance = afterArmor * (1 - resistance)`. `CombatApi.apply` rejects `NEXUS_CUSTOM` with status `INVALID` and reason `NEXUS_CUSTOM mitigation is calculation-only and cannot be applied`. M2.1 does not claim a safe Paper path that avoids duplicate vanilla armor/resistance.

Modifier scopes:

- `GLOBAL`: all requests; no scope key allowed.
- `SOURCE`: matches request `sourceActorId` or `sourceEntityId`; scope key must be canonical UUID text.
- `TARGET`: matches request `targetId`; canonical UUID text.
- `DAMAGE_TYPE`: matches request damage type ID; must reference a supported/registered damage type at registration time.

Recursive damage submission from a modifier evaluation is blocked: nested `calculate()` returns a rejected calculation with `Recursive damage submission is not allowed`; nested `apply()` returns a failed future with an `IllegalStateException` carrying the same message. Modifier evaluation runs without internal locks. Exceptions and invalid values fail closed with bounded reasons.

## Result and Paper application semantics

`DamageResult` never reports calculated damage as actual damage. It keeps the calculation, event-adjusted amount and measured health delta separate:

- **`INVALID`:** calculation rejected (unknown profile, unsupported type, modifier failure) or an unsupported application mode (`NEXUS_CUSTOM`). The adapter is not called.
- **Capacity rejection (`FAILED`):** when `maxPendingApplications` is reached, `apply()` completes with `FAILED` and reason `Pending damage application limit reached (maximum N)`. No adapter call is made and work is not silently queued.
- **`TARGET_UNAVAILABLE`:** target UUID is missing, invalid, dead, not `Damageable`, or its entity scheduler is retired; measured and event values are null.
- **`CANCELLED`:** Paper's `EntityDamageEvent` was cancelled, or zero calculated damage was declined without calling `damage()`. `eventAdjustedAmount` is null; measured health delta is retained when readable (often `0.0`).
- **`APPLIED`:** Paper accepted the damage call. `eventAdjustedAmount` is the observed `EntityDamageEvent.getFinalDamage()` when an event was captured (after listener and vanilla event modifiers), otherwise null. `observedHealthDelta` is `health before - health after` when both reads are valid, otherwise null. The target may still lose less health than calculated due to absorption, armor, invulnerability frames or other listeners.
- **`FAILED`:** adapter scheduling/application failure, adapter returned no result or no cancellation handle, pending application was rejected at capacity, or plugin shutdown completed a pending request with reason `NexusCombat is disabled`.

Paper adapter flow (`PaperCombatTargetAdapter`):

1. `apply()` may be called from any thread. It registers a pending application and schedules a global-region scheduler task. It returns a cancellation handle immediately.
2. The global-region task resolves the UUID with `Server#getEntity(UUID)`, checks `isValid()`, `isDead()` and `instanceof Damageable`, then schedules an entity-scheduler task and registers a retirement callback.
3. The entity-scheduler task re-checks validity, reads health before damage, creates `DamageSource.builder(org.bukkit.damage.DamageType.GENERIC).build()`, sets a thread-local event capture, and calls `Damageable.damage(amount, damageSource)`. After the call it reads health again and completes the outcome.
4. A `MONITOR`-priority `EntityDamageEvent` listener records the first event for the target UUID while the thread-local capture is active. It only observes the event; it never mutates it. External listeners may modify or cancel the damage before `MONITOR`.
5. If an event is captured, cancellation maps to `CANCELLED`; otherwise the event's final damage is reported as `eventAdjustedAmount` with status `APPLIED`. If no event was captured but health loss was observed, the result is `APPLIED` with null event amount. If neither occurred, the result is `CANCELLED` with reason `Paper did not fire a damage event and no health loss was observed`.

The adapter never uses deprecated `EntityDamageEvent.DamageModifier`, never blocks a server/entity thread with `.get()`/`.join()`, never sleeps, never accesses Bukkit entities from arbitrary worker threads, and never duplicates vanilla and custom mitigation. It re-checks the entity after scheduling so removal between submission and execution yields `TARGET_UNAVAILABLE`.

## Events

Uses the existing NexusCore `EventBus`. Events are immutable observation records; there are no mutable or cancellable engine events. Cancellation stays in the Paper damage layer.

- `DamageCalculationEvent(request, calculation)` is published synchronously on the caller thread for every `calculate()` call and every accepted `apply()` attempt (including rejection/unsupported/INVALID/capacity outcomes) while the engine is active. Calls rejected because the engine is disabled or because of recursive modifier submission do not publish events.
- `DamageAppliedEvent(result)` is published synchronously on whichever thread completes the application: the Paper entity/region thread for normal Paper completion, the closing thread during engine/plugin shutdown, or the adapter callback thread for other outcomes. It is published for every completed outcome, including `INVALID`, capacity failures and shutdown failures.

Event publication failures (for example a closed or failing bus) are logged as warnings and do not change calculation or application results. Event subscriptions are closeable through NexusCore `Subscription`.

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
```

Fields:

- `schema-version`: required integer `1`.
- `id`: required lowercase namespaced ID `namespace:key`; `nexus:default` is reserved for the built-in profile.
- `armor`: optional finite number in `[0, 1_000_000]`; default `0.0`.
- `resistances`: optional mapping from damage type key to finite fraction `[0, 1]`; default empty.
- `limits`: optional mapping with `max-damage` (default `1_000_000.0`, range `[0, 1_000_000]`) and optional `type-caps` mapping damage type keys to caps in `[0, 1_000_000]`.

Damage type keys are lowercase built-ins (`physical`, `fire`, `ice`, `lightning`, `poison`, `arcane`) or registered custom namespaced IDs (`namespace:key`). `true` (for example quote it as `'true'` in `type-caps`) is allowed for caps but rejected for resistances. Unquoted YAML `true` is parsed as a boolean key and rejected as a non-string field name; quote it.

Strict validation rejects unknown fields, duplicate YAML keys, non-string keys, non-mapping roots, multiple documents, empty/malformed YAML, invalid IDs, non-finite numbers (`.nan`, `.inf`), out-of-range numbers, unsupported damage types, TRUE resistances, duplicate profile IDs across files, tags/object construction attempts and files exceeding bounds. YAML is parsed into plain map/list/scalar values with SnakeYAML Engine; no scripts, expressions, reflection or arbitrary Java execution are allowed.

Reload is atomic: any error rejects the whole candidate snapshot and reports bounded file/field errors (`file: field: message`), keeping the last-known-good snapshot and its count. A failed initial load keeps only `nexus:default`. The profile directory is created if absent. Successful reload publishes a new immutable snapshot; valid profile files are limited to `maxProfiles - 1` because the built-in default counts toward the profile limit.

## Resource and concurrency limits (M2.1 defaults)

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
./gradlew :nexus-combat:test --no-daemon --console=plain
```

Executed results (2026-12-20):

- `./gradlew clean build --no-daemon --console=plain` — `BUILD SUCCESSFUL`. Totals: 28 `nexus-common` + 47 `nexus-core` + 37 `nexus-skills` + 71 `nexus-combat` = **183 tests passed**, 0 failed/errored/skipped.
- `nexus-combat` 71 tests cover contracts/validation/immutability, profile loader strictness and bounds, registry limits and close semantics, deterministic arithmetic/order/scopes/mitigation/TRUE/caps, modifier failure/recursion/concurrency, atomic reload and last-known-good preservation, application orchestration/statuses/truthful fields/capacity/shutdown/event threads, module lifecycle and bounded executor behavior.
- JAR: `nexus-combat/build/libs/nexus-combat-0.1.0-SNAPSHOT.jar` (396,856 bytes, 300 entries, 245 classes): 0 `io/github/zuyanh445/nexus/api/` classes, 0 unrelocated `org/snakeyaml/` entries, 255 entries under relocated `io/github/zuyanh445/nexus/combat/libs/snakeyaml/`, 0 Paper/Bukkit/SLF4J classes, third-party notices, expanded `paper-plugin.yml` and `nexus-module.yml`.
- Staging on disposable local Paper `26.3-277` (`26.3.build.277-stable`, SHA-256 `7b1ede07...c425`) with Java `25.0.5.1+2`, bound to `127.0.0.1:25599`, with NexusCore, NexusCombat and a temporary external probe plugin: service `nexus:combat` resolved (`CombatApi` class origin `nexus-core` JAR via `join-classpath`), 7 built-in types and 2 profiles loaded, `NEXUS_CUSTOM` calculation `(100 - 20) * (1 - 0.15) = 68.0`, `NEXUS_CUSTOM` apply rejected `INVALID`, real Zombie apply `APPLIED` calculated 5.0 / eventAdjusted 5.0 / healthDelta 5.0 (health 20 -> 15), listener-modified apply `APPLIED` calculated 10.0 / eventAdjusted 3.0 / healthDelta 3.0, listener-cancelled apply `CANCELLED` calculated 10.0 / eventAdjusted null / healthDelta 0.0 (health unchanged), missing UUID and dropped item `TARGET_UNAVAILABLE`, invalid reload rejected (`profileCount=2`) preserving last-known-good (68.0) then valid reload applied updated profile (45.0), 9 calculation events / 6 applied events observed, 22 probe checks passed with `failures=0`, service removed after disable (`present=false`), `NexusCombat disabled.`, `NexusCore runtime stopped cleanly`, exit code 0, no errors. Details are in [DEVELOPMENT_LOG.md](../development/DEVELOPMENT_LOG.md).
- Metadata: `nexus-module.yml` packaged and validated offline with the metadata parser (not dynamically loaded by Core).

## Known limitations (M2.1)

- `NEXUS_CUSTOM` is calculation-only; `apply()` is explicitly rejected. No custom armor parity or vanilla-mitigation suppression path is claimed.
- All applied damage uses Paper `minecraft:generic` damage type (`DamageSource.builder(DamageType.GENERIC)`). Paper's own armor, potion effects, invulnerability frames, absorption, difficulty and listeners still affect applied damage; `eventAdjustedAmount` and `observedHealthDelta` report what was observed, not a guarantee.
- Event capture uses a thread-local match on the first `EntityDamageEvent` for the target UUID during a synchronous `damage()` call. Nested damage to the same entity from another listener during that call can be misattributed as the captured event. No event means health-delta fallback or `CANCELLED`.
- `EntityDamageEvent.getFinalDamage()` semantics follow Paper's event definition; absorption and post-event processing may make measured health delta differ from event final damage.
- Pending applications complete only when Paper fires the entity scheduler task/callback. Shutdown cancels pending handles, completes their futures `FAILED`, and does not wait for entity tasks to run.
- Profile error reporting is bounded (32 entries + omission marker); alias limit applies to YAML collection aliases enforced by SnakeYAML Engine; file byte/code-point limits bound scalar content.
- `Source` scope matches either `sourceActorId` or `sourceEntityId`; there is no attacker attribution in the Paper `DamageSource` because the public request may have no source entity and M2.1 uses the generic damage source.
- No critical-strike, penetration or lower-bound fields, no item/stat integration, no database persistence of profiles or stats, no MythicMobs/MMOItems integration, no commands/permissions, no real player connection in staging, and no production deployment.
- NexusMobs is Planned and not implemented in this milestone.
