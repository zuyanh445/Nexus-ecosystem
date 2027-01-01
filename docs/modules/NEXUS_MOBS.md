# NexusMobs Specification

**Status: M2.2-1 (NexusMobs public API and Paper-free core) implemented 2026-12-29; M2.2-2 (Paper runtime adapter) implemented and verified locally on 2026-12-31 (branch `feature/m2-mobs-runtime`, PR pending independent review and owner acceptance). Evidence for both tasks is recorded below and in [TESTING_STRATEGY.md](../development/TESTING_STRATEGY.md) and [DEVELOPMENT_LOG.md](../development/DEVELOPMENT_LOG.md).**

NexusMobs provides custom mob and boss definitions, spawning, runtime identity, behavior orchestration, phases, equipment, drops and integration with NexusSkills and NexusCombat. M2.2-1 implements the Paper-free foundation: public API contracts, the mob definition domain model, a strict versioned YAML loader and validator, whole-set atomic catalog reload with last-known-good preservation, a deterministic two-phase boss state machine, a bounded weighted drop-table roller with injectable randomness, and the standalone module scaffold. M2.2-2 adds the Paper runtime adapter: runtime spawn/despawn lifecycle and limits, PDC identity and in-memory runtime registry, attribute/equipment/display application, death/external-removal cleanup, one drop-table roll per death, boss runtime phases and boss bars, and optional public-contract integration with NexusSkills and NexusCombat.

## Module and dependency boundaries

- Module ID: `nexus-mobs`; separate deployable Paper plugin JAR.
- Requires NexusCore; compiles against Paper and `nexus-api` only (`compileOnly`); no Gradle dependency on `nexus-core`, `nexus-combat`, `nexus-skills`, `nexus-items`, MythicMobs or MMOItems.
- Bundles SnakeYAML Engine 3.2 relocated to `io.github.zuyanh445.nexus.mobs.libs.snakeyaml.engine`; the JAR contains no `nexus-api`, Paper/Bukkit, SLF4J or unrelocated SnakeYAML classes.
- `paper-plugin.yml`: main `io.github.zuyanh445.nexus.mobs.NexusMobsPlugin`, `api-version: '26.3'`; required server dependency `NexusCore` (`load: BEFORE`, `join-classpath: true`); optional server dependencies `NexusSkills` (`load: BEFORE`, `required: false`, `join-classpath: false`) and `NexusCombat` (`load: AFTER`, `required: false`, `join-classpath: false`). NexusMobs still loads when either optional module is absent.
- `nexus-module.yml`: `schema-version: 1`, `id: nexus-mobs`, `version: 0.1.0-SNAPSHOT`, `nexus-api: '>=0.1.0 <0.2.0'`, `requires: [nexus-core]`, `optional: [nexus-skills, nexus-combat]`.
- Public contracts: `io.github.zuyanh445.nexus.api.mobs` in `nexus-api`, API version `0.1.0` (21 classes after M2.2-2).
- Service key: `MobsApi.SERVICE_KEY` = `nexus:mobs`.
- Data directory: `plugins/NexusMobs/`; mob definitions are loaded from `plugins/NexusMobs/mobs/*.yml`.
- Plugin lifecycle: `NexusMobsPlugin.onEnable` loads `NexusApi` from Paper's `ServicesManager`; if unavailable it logs an error and disables itself through Paper's plugin manager. It creates `MobEngine`, `PaperMobPlatform`, `MobRuntimeService` and `MobModule`, attaches the runtime to the engine, binds the platform listeners and starts `MobModule.start()`, which registers `MobsApi` under `nexus:mobs` and starts asynchronous initial loading on a bounded single-thread worker (`NexusMobs-Loader`). `onDisable` closes the module (service unregistered, reloads rejected, loader executor closed with bounded wait, catalog cleared), then the runtime (records drained, pending futures completed `FAILED`, owned entities/boss bars cleaned up), then the platform (listeners unregistered, tracked tasks cancelled, all boss bars removed). Close is idempotent and logs `NexusMobs disabled.`. M2.2 registers no commands, permissions or database resources.

## Public API (`nexus-api`)

All public values are immutable Java records/enums/contracts with no Bukkit, Paper, World, Location or live entity references.

| Type | Purpose |
|---|---|
| `MobsApi` | Service contract: `definitions()`, `definition(id)`, `reload()` plus M2.2-2 default runtime methods `spawn(MobSpawnRequest)`, `despawn(UUID)`, `runtimeMobs()`, `runtimeMobs(definitionId)`, `runtimeMob(UUID)`; `SERVICE_KEY` = `nexus:mobs` |
| `MobSpawnRequest` | Immutable spawn request: validated namespaced definition ID, world name (1..64 chars), finite coordinates, optional finite yaw/pitch |
| `MobSpawnResult` | Immutable spawn outcome: `status` = `SPAWNED`/`REJECTED`/`FAILED`, definition ID, optional entity/instance UUID, non-blank reason for non-spawned outcomes |
| `MobDespawnResult` | Immutable despawn outcome: `status` = `DESPAWNED`/`NOT_FOUND`/`FAILED`, entity UUID, non-blank reason for non-despawned outcomes |
| `MobRuntimeSnapshot` | Immutable runtime view: entity UUID, instance UUID, definition ID, optional `BossPhase` (`null` for non-boss) |
| `MobDefinition` | Immutable schema v1 mob definition: schema version, namespaced mob ID, supported vanilla entity type, optional display name, attribute map, equipment map, drop table and optional boss configuration |
| `MobReloadResult` | Success flag, active definition count, bounded error list |
| `MobAttribute` | Supported attribute IDs with inclusive bounds: `MAX_HEALTH`, `MOVEMENT_SPEED`, `ATTACK_DAMAGE`, `ATTACK_SPEED`, `ARMOR`, `ARMOR_TOUGHNESS`, `KNOCKBACK_RESISTANCE`, `FOLLOW_RANGE` |
| `MobEquipmentSlot` | Supported slots: `main-hand`, `off-hand`, `head`, `chest`, `legs`, `feet` |
| `MobIdentifiers` | Identifier formats and validation helpers for namespaced IDs, entity types and item IDs |
| `BossPhase` | Ordered phases `PHASE_1` (initial) and `PHASE_2` (second) |
| `BossConfig` | Immutable boss configuration: finite threshold strictly in `(0, 1)` and integer cooldown in `[0, 1_200_000]` ticks |
| `BossStateSnapshot` | Immutable transition input: finite health ratio in `[0, 1]`, non-negative tick, active flag, removed flag |
| `BossTransitionResult` | Immutable evaluation result: transitioned flag, previous/current phase, evaluated tick, total transitions (0 or 1), non-blank reason |
| `DropEntry` | Immutable weighted entry: stable namespaced ID, validated vanilla item ID, positive finite weight in `(0, 100_000]`, inclusive quantities in `[1, 64]` with `min <= max` |
| `DropTable` | Immutable table of at most 64 entries with unique IDs, sorted by entry ID, total weight finite and at most `1_000_000`; `EMPTY` is valid |
| `DroppedItem` | One rolled item stack: entry ID, item ID, quantity in `[1, 64]` |
| `DropRollResult` | Immutable list of dropped items in roll order; empty list for empty table or zero rolls |
| `DropRandomSource` | Injectable functional random source `nextDouble()` returning a finite value in `[0, 1)` |

`MobsApi` thread and error contracts:

- `definitions()` returns an immutable list snapshot ordered by mob ID. `definition(id)` returns empty for null or unknown IDs. Snapshots contain no live Bukkit objects and remain valid after a later reload.
- `reload()` validates on the bounded background worker and returns `CompletableFuture<MobReloadResult>`. It fails with `IllegalStateException` when the engine is disabled or not started, and with `RejectedExecutionException` when the reload queue is full. A `MobReloadResult` is returned for all domain load outcomes, including validation failure.
- Default `spawn(request)` and `despawn(entityId)` reject null arguments and fail with `UnsupportedOperationException` when no runtime is attached. With a runtime attached, they return futures: `spawn` fails with `IllegalStateException` when disabled, otherwise resolves `SPAWNED`/`REJECTED`/`FAILED` (validation, limits, queue full, platform rejection/failure); `despawn` fails with `IllegalStateException` when disabled, otherwise resolves `DESPAWNED`/`NOT_FOUND`/`FAILED`. `runtimeMobs*` and `runtimeMob` return immutable snapshots from the in-memory registry without touching the world or loading chunks.
- All methods are safe from any thread. Callers must not block the Paper server thread waiting for reload/spawn/despawn futures.

## Mob definition schema v1

One YAML file per mob under `plugins/NexusMobs/mobs/*.yml`. Only regular `.yml` files directly in that directory are loaded (sorted by file name); non-`.yml` files and nested directories are ignored. Each file is one YAML document whose root is a mapping.

### Root fields

| Field | Required | Rules |
|---|---|---|
| `schema-version` | Yes | YAML integer; must equal `1` |
| `id` | Yes | Lowercase namespaced ID matching `[a-z][a-z0-9_.-]{0,63}:[a-z][a-z0-9_./-]{0,127}`; unique across all files |
| `entity-type` | Yes | Supported vanilla entity identifier from the allowlist below (`minecraft:<key>`) |
| `display-name` | No | Non-blank plain text, at most 64 Unicode code points, no ISO control characters and no legacy formatting character `§` (U+00A7) |
| `attributes` | No | Mapping of supported attribute IDs to finite numbers inside the attribute bounds; missing means empty |
| `equipment` | No | Mapping of supported equipment slots to validated vanilla item identifiers; missing means empty |
| `drops` | No | List of bounded weighted drop entries (see below); missing or `[]` means an empty drop table |
| `boss` | No | Mapping with two-phase boss configuration; missing means no boss configuration |

Supported vanilla entity types (exact list, `minecraft:` prefix): `blaze`, `bogged`, `breeze`, `cave_spider`, `creeper`, `drowned`, `elder_guardian`, `ender_dragon`, `enderman`, `endermite`, `evoker`, `ghast`, `guardian`, `hoglin`, `husk`, `magma_cube`, `phantom`, `piglin_brute`, `pillager`, `ravager`, `shulker`, `silverfish`, `skeleton`, `slime`, `spider`, `stray`, `vex`, `vindicator`, `warden`, `witch`, `wither`, `wither_skeleton`, `zoglin`, `zombie`, `zombified_piglin`.

### Supported attributes and bounds

Inclusive finite bounds; authored values outside the bounds are rejected and never clamped:

| Attribute ID | Enum | Minimum | Maximum |
|---|---|---:|---:|
| `minecraft:max_health` | `MobAttribute.MAX_HEALTH` | 1.0 | 1024.0 |
| `minecraft:movement_speed` | `MobAttribute.MOVEMENT_SPEED` | 0.0 | 10.0 |
| `minecraft:attack_damage` | `MobAttribute.ATTACK_DAMAGE` | 0.0 | 2048.0 |
| `minecraft:attack_speed` | `MobAttribute.ATTACK_SPEED` | 0.0 | 1024.0 |
| `minecraft:armor` | `MobAttribute.ARMOR` | 0.0 | 30.0 |
| `minecraft:armor_toughness` | `MobAttribute.ARMOR_TOUGHNESS` | 0.0 | 20.0 |
| `minecraft:knockback_resistance` | `MobAttribute.KNOCKBACK_RESISTANCE` | 0.0 | 1.0 |
| `minecraft:follow_range` | `MobAttribute.FOLLOW_RANGE` | 0.0 | 2048.0 |

### Equipment and item identifier format

Supported equipment slots (exact lowercase keys): `main-hand`, `off-hand`, `head`, `chest`, `legs`, `feet`. Each value must be a vanilla item identifier matching `minecraft:[a-z][a-z0-9_]{0,63}`; only the `minecraft` namespace is accepted. M2.2-1 validates the identifier syntax and namespace only; resolving item IDs against Paper's item registry and applying equipment belong to M2.2-2.

### Drops

`drops` is a list of at most 64 entries. Each entry is a mapping with exactly these required fields:

| Field | Rules |
|---|---|
| `id` | Stable lowercase namespaced ID; unique within the table |
| `item` | Vanilla item identifier matching `minecraft:[a-z][a-z0-9_]{0,63}` |
| `weight` | Finite number greater than `0` and at most `100000.0`; total table weight must be finite and at most `1000000.0` |
| `min-quantity` | YAML integer in `[1, 64]` |
| `max-quantity` | YAML integer in `[1, 64]`; must be at least `min-quantity` |

No NexusItems integration exists in M2.2-1. Only the `minecraft` namespace is accepted.

### Boss configuration

`boss` is a mapping with exactly these required fields:

| Field | Rules |
|---|---|
| `transition-threshold` | Finite number strictly between `0` and `1` (exclusive) |
| `transition-cooldown-ticks` | YAML integer in `[0, 1200000]` |

### Strict validation and limits

Rejected with actionable errors: unknown fields at any level, non-string field names, wrong YAML types, duplicate YAML keys, multiple YAML documents, empty documents, non-mapping roots, unsafe YAML tags, malformed IDs, unsupported entity types, unsupported attribute IDs, unsupported equipment slots, invalid item identifiers, non-finite or out-of-range numbers, invalid quantities, duplicate drop entry IDs, invalid boss values and duplicate mob IDs across files. SnakeYAML Engine returns plain values only; no scripts, expressions, reflection or Java object construction are performed.

Bounded limits:

| Limit | Value |
|---|---:|
| Mob `.yml` files per directory | 64 |
| Definitions per catalog | 64 |
| Bytes per file (strict UTF-8, one BOM removed) | 65,536 |
| YAML code points per file | 65,536 |
| YAML collection aliases per file | 20 |
| Queued definition load/reload tasks | 16 |
| Reported errors per load (plus one omission marker) | 32 |
| Drop entries per table | 64 |
| Rolls per request | 16 |
| Weight per drop entry | `(0, 100000]` |
| Total weight per drop table | `[0, 1000000]` |
| Display-name length | 64 Unicode code points |
| Boss threshold | `(0, 1)` |
| Boss cooldown | `[0, 1200000]` ticks |

Errors use the format `<file>: mob '<id>': <field>: <message>` when a valid mob ID is available (for example `mob.yml: mob 'example:broken': attributes.minecraft:armor: must be between 0.0 and 30.0`), or `<file>: <field>: <message>` for errors before an ID is validated. Duplicate IDs report `two.yml: mob 'example:same': id: duplicate mob ID 'example:same' (already defined in one.yml)`. Directory-level errors use the directory name.

## Atomic catalog reload

The loader is `MobDefinitionLoader`; the catalog owner is `MobEngine` with an immutable `MobCatalogStore` snapshot. Reload policy is **whole-set atomicity**:

1. Parse every candidate `.yml` file into temporary immutable `MobDefinition` values.
2. Validate every file and reject duplicate mob IDs across files.
3. Build one complete immutable candidate catalog sorted by mob ID.
4. Publish the snapshot only when the entire candidate set is valid.

If any file fails, the whole candidate set is rejected and the previous active catalog stays unchanged. The reload result is `MobReloadResult(false, <last-known-good count>, errors)`. A failed initial load leaves the catalog empty; a later fully valid reload replaces the whole snapshot, including removing mobs whose files were deleted. Successful publication swaps the single catalog snapshot under the engine state lock, and read snapshots are immutable.

## Two-phase boss state machine

`BossStateMachine` is a pure Java, Paper-free deterministic state machine. It is not tied to Paper events or scheduler implementation; M2.2-2 provides the runtime adapter.

- Exactly two ordered phases: `PHASE_1` (initial) and `PHASE_2` (second).
- One-way transition from `PHASE_1` to `PHASE_2`; maximum total transitions is one.
- Transition condition: `healthRatio <= transitionThreshold` on an immutable `BossStateSnapshot(healthRatio, currentTick, active, removed)`.
- A removed boss cannot transition (`Boss is removed`); an inactive boss cannot transition (`Boss is inactive`); a boss already in `PHASE_2` cannot transition (`Boss is already in the second phase`); a health ratio above the threshold does not transition.
- Evaluation is synchronized, deterministic and idempotent: repeated evaluations of the same snapshot cannot transition twice, a large health change (for example 1.0 to 0.0) causes at most one transition, and no same-tick re-entry or recursive processing exists.
- `BossTransitionResult` records the transition flag, previous/current phase, evaluated tick, total transitions (0 before transition, 1 after) and a bounded reason.
- Snapshot validation rejects non-finite or out-of-`[0, 1]` health ratios and negative ticks; `BossConfig` validation rejects out-of-range threshold/cooldown values.
- Cooldown: `transition-cooldown-ticks` is validated and kept as the minimum tick gap between transitions. Because the two-phase MVP permits only one transition, the gate cannot block that first transition; it exists for a future multi-phase extension.

## Weighted drop engine

`DropTableRoller` is a pure Java, Paper-free weighted drop-table roller using an injectable `DropRandomSource`.

- Selection is **with replacement**: every roll independently selects one entry from the full table.
- Entries are evaluated in the stable entry-ID order enforced by `DropTable`, so results do not depend on authoring or map iteration order.
- Maximum 64 entries per table and 16 rolls per request. Zero rolls are valid and return an empty result; negative or greater-than-16 rolls are rejected.
- Empty tables and zero total weight produce no drops without drawing randomness. Entry weight `<= 0` is rejected at contract construction, so a non-empty table always has positive total weight.
- Per roll, `nextDouble()` is called twice: first for selection and then for quantity. Selection computes `target = nextDouble() * totalWeight` and chooses the first sorted entry whose cumulative weight is greater than `target` (falling back to the last entry for floating-point rounding at the upper boundary). Quantity computes `minQuantity + floor(nextDouble() * (maxQuantity - minQuantity + 1))`, giving an inclusive deterministic quantity in `[min, max]`.
- Invalid random output (non-finite, negative, or `>= 1`) fails with `IllegalStateException` instead of being clamped.

## M2.2-1 verification

- Build/tests actually run (Java 25.0.5.1+2, Temurin): `./gradlew clean build --no-daemon --console=plain` -> `BUILD SUCCESSFUL in 20s`; totals 9 `nexus-api` + 28 `nexus-common` + 47 `nexus-core` + 37 `nexus-skills` + 133 `nexus-combat` + 41 `nexus-mobs` = **295 tests**, 0 failed/errored/skipped.
- New tests: `MobContractsTest` (9) in `nexus-api`; in `nexus-mobs`: `MobDefinitionLoaderTest` (14), `MobEngineReloadTest` (6), `MobModuleLifecycleTest` (3), `BossStateMachineTest` (9), `DropTableRollerTest` (9) = 41.
- JAR inspection: `nexus-mobs-0.1.0-SNAPSHOT.jar` = 373,512 bytes, 291 entries, 236 classes, SHA-256 `e67cd4df1b71a3cd86c3ea577bb08dd729d091b05d0ae77b2e4192f2e8eb92f4`; 0 `io/github/zuyanh445/nexus/api/` classes, 255 entries under relocated `io/github/zuyanh445/nexus/mobs/libs/snakeyaml/`, 0 unrelocated `org/snakeyaml/` entries, 0 Paper/Bukkit/SLF4J classes and 4 `META-INF/third-party/` entries; expanded `paper-plugin.yml` and `nexus-module.yml` verified (values above). Offline `ModuleMetadataParser`/`ModuleDependencyValidator` validation of `nexus-core`, `nexus-mobs`, `nexus-combat` and `nexus-skills` against API `0.1.0` returned `VALIDATION_ERRORS=[]`; `nexus-api` JAR and `nexus-core` JAR (12,896,940 bytes) each contain 15 mobs API classes.
- Source check: only `NexusMobsPlugin.java` imports Bukkit (`org.bukkit.plugin.java.JavaPlugin`); 0 Bukkit/Paper references exist in `nexus-api/src/main/java/io/github/zuyanh445/nexus/api/mobs` and in the Paper-free loader/engine/boss/drop classes.
- Examples: both `docs/examples/mobs/zombie_scout.yml` and `docs/examples/mobs/bone_colossus.yml` loaded with the real loader (`EXAMPLES_SUCCESS=true`, `EXAMPLES_IDS=[nexus:bone_colossus, nexus:zombie_scout]`, `EXAMPLES_ERRORS=[]`).
- CI: recorded in the PR handoff; workflow `CI` runs `./gradlew build --no-daemon --console=plain` on the final PR head.
- Not run: Paper staging runtime launch (M2.2-1 has no spawning/PDC/listeners/scheduler; runtime staging acceptance belongs to M2.2-2), MockBukkit (no dependency), real player connection, MySQL, MythicMobs/MMOItems compatibility and production deployment.

## M2.2-2 Paper runtime adapter (implemented)

### Runtime structure and limits

- Split into a Paper-free coordinator and a thin Paper adapter: `MobRuntimeService` (spawn/despawn orchestration, lifecycle callbacks, boss evaluation entry points, combat routing), `MobRuntimeRegistry` (in-memory indexes by entity UUID and instance UUID plus definition/world counters), `MobRuntimeRecord` (immutable identity/definition/world plus phase state; evaluates only the existing `BossStateMachine`), `MobRuntimeLimits`, `MobIdentity`, the capability interface `MobPlatform`, `MobSkillDispatcher` and `MobCombatIntegration`; Paper-specific work lives only in `PaperMobPlatform`.
- `MobEngine.attachRuntime(MobRuntimeService)` attaches a runtime at most once and is rejected after close. `MobEngine.close()` closes the runtime before its loader executor/catalog. Without an attached runtime, `MobsApi.spawn/despawn` keep the compatible default behavior (`UnsupportedOperationException`) and runtime snapshots are empty.
- Default limits: **256 active mobs total, 64 active per definition, 128 active per world, 32 pending operations** (pending spawns + pending despawns). Spawn requests are prechecked before entity creation, with pending spawns reserving active-limit slots in addition to registered records, and limits are rechecked atomically in the registry at the `ready` callback; queue-full and limit hits return `REJECTED`/`FAILED` with a reason. Duplicate entity UUID or duplicate runtime instance UUID is rejected and the newly created entity is discarded; a late `ready` after settlement/close also discards the entity.

### PDC identity and runtime registry

- PDC is the only authoritative identity. Keys are in the NexusMobs plugin namespace (`nexusmobs`):

| Key | Type | Value |
|---|---|---|
| `mob_definition` | `STRING` | Namespaced definition ID, for example `nexus:zombie_scout` |
| `mob_instance` | `STRING` | Runtime instance UUID string, unique per spawn |
| `mob_schema_version` | `INTEGER` | `1` |

- Display name, lore, attributes, equipment and scoreboard tags are presentation/state, not identity. Every despawn/discard/cleanup checks the expected definition ID, instance UUID and schema version before removing an entity, so unrelated vanilla or other-plugin entities are never removed.
- Runtime records store only UUIDs, immutable `MobIdentity`/`MobDefinition` snapshots and world name, never live Bukkit entities. Records are indexed by entity UUID and instance UUID; `runtimeMobs()` returns snapshots ordered by entity UUID, and `runtimeMobs(definitionId)` filters by definition ID.
- Limitation: the registry is an in-memory runtime cache. Existing saved entities that carry NexusMobs PDC data from a previous server run are not rediscovered or re-registered on startup; removal events prune records created in the current runtime. Chunk unload/removal is observed through `EntityRemoveEvent` (all causes except `DEATH`), which removes the runtime record and boss bar without a death trigger.

### Spawn, initialization and despawn

- `PaperMobPlatform` schedules spawn preparation on the global region scheduler and entity creation on the region scheduler for the target location (standard Paper main thread). Prechecks reject unknown world, unsupported/non-spawnable/non-living entity type, Y coordinate outside world height, location outside the world border, and unloaded chunk (`Chunk at the spawn location is not loaded`); chunks are never force-loaded by spawn validation or cleanup.
- On the owning thread the entity is created with `World#spawnEntity(location, type, false)`. Initialization writes the three PDC keys, applies every configured attribute through `AttributeInstance#setBaseValue`, resolves max health from `Attribute.MAX_HEALTH`, sets health to max, sets the plain-text custom name and visibility, and resolves equipment item IDs through `Registry.MATERIAL` into `EquipmentSlot` items (silent). Any failure or invalid/dead entity removes the partial entity and completes the spawn future `FAILED`; the runtime record is registered only after initialization succeeds (`ready` callback), then the spawn boss bar (for bosses) and `MOB_SPAWN` skills are dispatched.
- `despawn(entityId)` returns `NOT_FOUND` for unregistered/unknown UUIDs (including unrelated vanilla/other-plugin entities) without touching the entity. For a registered mob the record and boss bar stay active while despawn is pending, and a second concurrent despawn for the same entity resolves `FAILED` (`Despawn is already in progress for this entity`) without scheduling another attempt. Global/entity scheduler tasks verify PDC identity, call `Entity#remove()` and confirm the entity is gone before the future resolves `DESPAWNED`; the runtime removes the record and boss bar only after that success. A scheduling failure, identity mismatch, retired scheduler or removal failure resolves `FAILED` with a reason and leaves the runtime record, entity and boss bar intact so the despawn can be retried. Shutdown still completes pending despawns `FAILED` and cleans up records and pending-despawn entities. When disabled, `spawn`/`despawn` futures fail with `IllegalStateException("NexusMobs is disabled")`.
- Death handling (`EntityDeathEvent`, MONITOR) claims the record exactly once: duplicate death events are ignored, the boss bar is removed, `MOB_DEATH` is dispatched, and the Paper adapter rolls the drop table **once** (`DropTableRoller.roll(table, 1, random)`) and drops valid rolled vanilla items naturally at the death location. Empty tables drop nothing. External removal (`EntityRemoveEvent` causes other than `DEATH`) cleans the record/boss bar silently and does not dispatch `MOB_DEATH`.

### Boss runtime and boss bars

- Boss health changes are observed on non-cancelled `EntityDamageEvent` at MONITOR priority. The Paper adapter computes predicted remaining health as `currentHealth - finalDamage`, ignores non-finite values, dead/invalid entities and non-positive remaining health, clamps the ratio to `[0, 1]` and calls `MobRuntimeService.handleBossHealthChange`. Non-bosses and unknown/removed bosses are no-ops.
- Phase evaluation reuses the existing `BossStateMachine` one-way non-recursive transition (`PHASE_1 -> PHASE_2`, at most one transition). Concurrent evaluations transition at most once; the runtime marks a record removed whenever it leaves the registry, and `handleBossHealthChange` passes that state to the state machine and rechecks registry membership and the removed flag before returning or dispatching. After removal, an invalid ratio (`IllegalArgumentException` from contract validation), non-boss or missing record cannot transition. Boss bars are updated on spawn and on every evaluated health change.
- `MOB_PHASE_TRANSITION` is dispatched only when `BossTransitionResult.transitioned()` is true, after the state change, with variables `mob_id`, `mob_instance_id`, `phase` (for example `PHASE_2`) and `previous_phase` (for example `PHASE_1`); repeated damage in `PHASE_2` never dispatches again.
- Boss bars are Adventure `BossBar` instances with `Color.RED`, `Overlay.PROGRESS`, title `<display-name or definition id> - Phase 1|Phase 2` and progress equal to the clamped health ratio. Audience membership is refreshed on updates: at most **32** players in the boss world within **48 blocks**, nearest first with UUID tie-break; no per-player repeating tasks exist. Bars are hidden and removed on death, external removal, despawn, failed scheduling and plugin shutdown.

### NexusSkills integration

- NexusMobs consumes only the public `SkillsApi` service from `api.services().find(SkillsApi.SERVICE_KEY)`; there is no Gradle dependency on `nexus-skills` and no second skill engine. It registers the bounded lifecycle trigger names `MOB_SPAWN`, `MOB_DEATH` and `MOB_PHASE_TRANSITION` best-effort when the service is available (at runtime construction and immediately before every dispatch; duplicate registration is skipped after `isRegistered`). The optional Paper dependency declares NexusSkills `load: BEFORE`, so the Skills service is normally registered before NexusMobs enables.
- On each lifecycle event, loaded skill definitions whose `SkillDefinition.trigger()` equals the trigger name are sorted by skill ID and invoked through `SkillsApi.invoke` asynchronously, capped at **16 skills per event**. Invocation has caster UUID = mob entity UUID, no explicit targets, the immutable event location snapshot, and variables `mob_id`, `mob_instance_id` (plus `phase`/`previous_phase` for phase transitions). Invocation/rejection/registration failures are contained and logged at FINE; close stops dispatch and ignores late completions. No server thread is blocked waiting for skill results.
- API gap behavior: schema v1 has no per-mob skill binding, so every loaded skill that uses a matching trigger runs for every mob (bounded by 16). TriggerRegistry has no unregister; registered triggers remain until NexusSkills closes. SkillsApi has no pre-load trigger registration hook, so if the NexusSkills asynchronous initial load finishes before NexusMobs registers the triggers, skills using `MOB_*` triggers fail that initial load and need a reload after NexusMobs is enabled. On `MOB_DEATH` the caster UUID refers to a dead entity, so `SkillContext.caster()` may be empty; skills should use `mob_id`/`mob_instance_id` variables and the location snapshot. Mobs does not assume any skill invocation succeeded.

### NexusCombat integration

- NexusMobs consumes only the public `CombatApi` service from `api.services().find(CombatApi.SERVICE_KEY)`; there is no Gradle dependency on `nexus-combat` and no duplicate damage/mitigation pipeline. When Combat is absent, vanilla mob attacks are untouched.
- `EntityDamageByEntityEvent` (HIGHEST, ignoreCancelled) on a living damager that has an active runtime mob record calls `MobRuntimeService.routeMobAttack`, which submits exactly one `DamageRequest` per accepted hit: random request ID, null source actor, `sourceEntityId` = mob UUID, `sourceModule` = `nexus:mobs`, `targetId` = victim UUID, `DamageType.PHYSICAL`, `baseAmount` = event base damage, `profileId` = `nexus:default` (null fallback), empty context, `DamageMitigationMode.PAPER_VANILLA`, `Penetration.NONE`, null critical. The original Paper event is cancelled only when `CombatApi.apply` returns a non-exceptional future that is not immediately completed with `DamageResult.Status.FAILED`; an immediate exception, an immediately exceptional/cancelled future or an immediate `FAILED` result leaves the vanilla event path untouched. An immediately completed non-`FAILED` result (for example `VETOED` or `APPLIED`) is treated as the engine's decision and cancels the vanilla event so a veto suppresses damage and an applied result is not duplicated. NexusCombat's adapter applies the damage once with a generic damage source, so no recursion into the mob attack bridge occurs.
- API gaps: schema v1 has no per-mob combat profile binding or stat mapping, so all mob attacks use `nexus:default` and the vanilla event's base damage; a late asynchronous combat failure cannot restore the already-cancelled vanilla event (the failure is observed only through the returned future/events); no combat profile is assigned to spawned mobs.

### Reload and shutdown

- A successful definition reload swaps the catalog atomically. Existing runtime records keep the frozen `MobDefinition` snapshot captured at spawn (display/attributes/drops stay as spawned); new spawns use the new definitions. Reload does not register extra listeners, tasks or boss bars and does not replace the runtime. Failed reload preserves the last-known-good catalog and runtime state.
- On disable, `NexusMobsPlugin.closeQuietly` closes the module (unregisters `MobsApi`, rejects reloads, clears catalog), then the runtime and then the platform. Runtime close is idempotent: it marks closed, closes skill/combat integrations, drains registry records and pending operations, completes pending spawn/despawn futures `FAILED` (`NexusMobs is disabled`), removes all boss bars, and removes every runtime-owned entity and pending-despawn entity only when PDC identity matches. Platform close unregisters all listeners, cancels tracked scheduler tasks and removes any remaining boss bars. Shutdown cleanup runs synchronously on the server thread; non-primary-thread cleanup calls are scheduled through the global region scheduler.

### M2.2-2 verification

- Build/tests actually run after the 2027-01-01 review follow-up fixes (Java 25.0.5.1+2 Temurin): `./gradlew clean build --no-daemon --console=plain --max-workers=1` -> `BUILD SUCCESSFUL in 43s`; totals 14 `nexus-api` + 28 `nexus-common` + 47 `nexus-core` + 37 `nexus-skills` + 133 `nexus-combat` + 78 `nexus-mobs` = **337 tests**, 0 failed/errored/skipped. Targeted `:nexus-mobs:test --tests 'io.github.zuyanh445.nexus.mobs.runtime.*'` passed. `--max-workers=1` was required on this local Windows host because the default parallel test workers hit the host paging-file/native-memory limit (JVM `os::commit_memory` failure), not a code/test failure.
- New tests: `MobRuntimeContractsTest` (5) in `nexus-api`; in `nexus-mobs`: `MobRuntimeRegistryTest` (5), `MobRuntimeRecordTest` (5), `MobRuntimeServiceTest` (16), `MobSkillDispatcherTest` (5), `MobCombatIntegrationTest` (4), `MobEngineRuntimeTest` (2) = 37 new (41 + 37 = 78 `nexus-mobs`). Coverage includes contract/default-method validation, registry duplicates/limits/snapshots/drain/close, boss record transitions/removed/inactive/concurrency/marked-removed guard, spawn success/unknown definition/platform reject/fail/duplicate-discard/limits/queue-full/pending-limit-reservation/late-ready cleanup/close pending cleanup, despawn success/not-found/failure/scheduling failure/duplicate-pending rejection/retry-after-failure/record-and-boss-bar retention/boss-bar cleanup, death claim once and skill variables, external removal without death trigger, boss health/bar updates and single transition under concurrency, skill trigger registration/idempotence/ordering/cap/variables/failures/close/late service, combat request fields/absent/closed/immediate exceptional failure/immediate FAILED result/validation, and engine attach/runtime delegation/reload frozen snapshot/close cleanup/no-runtime defaults.
- JAR inspection (final build after follow-up fixes): `nexus-mobs-0.1.0-SNAPSHOT.jar` = **426,478 bytes**, 313 entries, SHA-256 `8dc50730666031ad7f815201bdf75a23244b85268f073014c6b774ca008c0989`; 32 non-relocated module classes, 255 entries under relocated `io/github/zuyanh445/nexus/mobs/libs/snakeyaml/`, 4 `META-INF/third-party/` entries, 0 `io/github/zuyanh445/nexus/api/` classes, 0 unrelocated `org/snakeyaml/` entries and 0 Paper/Bukkit/SLF4J classes. Expanded `paper-plugin.yml` has NexusCore required BEFORE join-classpath, NexusSkills optional BEFORE, NexusCombat optional AFTER; expanded `nexus-module.yml` has `optional: [nexus-skills, nexus-combat]`. Offline `ModuleMetadataParser`/`ModuleDependencyValidator` validation of `nexus-core`, `nexus-mobs`, `nexus-combat`, `nexus-skills` against API `0.1.0` returned `VALIDATION_ERRORS=[]`; `nexus-api` JAR and `nexus-core` JAR each contain 21 mobs API classes.
- Paper staging (final build): disposable Paper `26.3-277` (`26.3.build.277-stable`, SHA-256 `7b1ede07ecd07adea3b6fa1f6438a4e05c9ad7884306f9f91529e702be66c425`) on Java `25.0.5.1+2`, bound to `127.0.0.1:25599`, with NexusCore, NexusSkills, NexusCombat, NexusMobs, both example mobs plus temporary staging-only definitions `nexus:probe_drop` (100% `minecraft:diamond` drop) and `nexus:probe_reload`, and a temporary external probe plugin (not committed). Result: `STAGING PROBE COMPLETE failures=0 ok=35`, exit code 0; shutdown logs `NexusCombat disabled.`, `NexusMobs disabled.`, `NexusSkills disabled.`, `NexusCore runtime stopped cleanly`, `NexusCore disabled.` with no Nexus exceptions. Checks included: 4 definitions loaded; trigger names `[MOB_SPAWN, MOB_DEATH, MANUAL, MOB_PHASE_TRANSITION]`; 3 probe skills reloaded; rejection reasons for unknown definition, unknown world, unloaded chunk (far chunk remained unloaded), Y outside world height and outside world border; scout PDC `nexusmobs:mob_definition=nexus:zombie_scout`, matching instance and schema `1`, display `Zombie Scout` visible, health/max 30.0, movement speed 0.27, attack damage 5.0, armor 2.0, main hand `IRON_SWORD`, head `LEATHER_HELMET`; boss display `Bone Colossus`, health/max 200.0, speed 0.22, attack damage 12.0, armor 8.0, armor toughness 4.0, knockback resistance 0.5, main hand `STONE_SWORD`, head `IRON_HELMET`, initial `PHASE_1`; no phase change after a small hit, single transition to `PHASE_2` at remaining health 60.0 with exactly one `MOB_PHASE_TRANSITION` skill invocation (`phase=PHASE_2`, `previous_phase=PHASE_1`) and no second invocation after more damage; `MOB_SPAWN` invocation for scout and boss with `mob_id`/`mob_instance_id`; combat-routed mob attack produced exactly one `DamageAppliedEvent` (`sourceModule=nexus:mobs`, `sourceEntityId` = mob, `targetId` = vanilla zombie, `PHYSICAL`, base 4.0, profile `nexus:default`, `PAPER_VANILLA`, `APPLIED`, event-adjusted 4.0, observed delta 4.0, victim health 20.0 -> 16.0, attacker health 30.0 -> 30.0); despawn of owned mob `DESPAWNED` and entity removed, repeat `NOT_FOUND`, unrelated vanilla zombie `NOT_FOUND` and left valid; external `remove()` cleaned the runtime record with 0 death skills; zombie death cleaned the record, dropped the custom `DIAMOND` from the probe drop table and dispatched exactly one `MOB_DEATH` skill with variables (dead caster id resolved to null `caster` in NexusSkills, as expected); reload kept an existing `Probe Reload One` mob on its frozen 20-health definition while a new spawn received `Probe Reload Two` 35-health definition; reload mobs despawned; final runtime had scout and boss live and shutdown completed cleanly. The only unrelated startup line was Paper/Mojang's empty flat-world generator `ERROR: No key layers in MapLike[{}]`.
- Not run: MockBukkit (no repository dependency), real player connection or visual boss-bar inspection (no players were connected; audience code path with 0 players ran without errors), MySQL, persistent entity rediscovery after restart, MythicMobs/MMOItems/ModelEngine compatibility, production deployment, and CI result is recorded in the PR handoff.

### M2.2-2 API gaps and limitations

- `TriggerRegistry` has no unregister; trigger registration is best-effort and persists until NexusSkills closes. Trigger names may be registered after an asynchronous NexusSkills initial load; reload skills after NexusMobs enable if their initial load reported unknown `MOB_*` triggers.
- Schema v1 has no per-mob skill binding, phase-exit/timed ability triggers, or per-mob combat profile/stat binding; every loaded skill with a matching `MOB_*` trigger runs for every mob (sorted, capped at 16), and every mob attack uses `nexus:default`. No `mob_id` filtering is performed by NexusMobs.
- `SkillsApi` provides no trigger-registration lifecycle callback and no guarantee that `SkillContext.caster()` resolves a dead caster on death; use variables and location. `CombatApi.apply` is asynchronous, so an accepted request that fails later with a non-`APPLIED` result or exceptional completion cannot restore the already-cancelled vanilla attack event; a stronger fallback/rollback guarantee requires a NexusCombat contract/design decision and is not changed in M2.2-2.
- The runtime registry is not rebuilt from saved PDC entities at startup (no entity scan/adoption API in M2.2-2); boss bars and runtime records disappear on server restart while PDC remains on saved entities. No persistence/database, commands, permissions, reload command, advanced AI, multi-phase boss beyond two phases, timed/phase-exit triggers, rendering, loot redesign or production deployment.
- Boss bar audience refresh occurs only on spawn/health-change events and never on a per-player timer; no real-player visual verification was performed. Chunk unload handling relies on Paper `EntityRemoveEvent` and has no separate chunk-load restore.

## M2.2 implementation scope and non-goals

M2.2-1 (implemented, above) covers definitions, atomic reload, boss state contracts/state machine and drop-table contracts/roller. M2.2-2 (implemented, above) adds Paper runtime spawning/despawning, PDC identity and runtime registry, attributes/display/equipment initialization, death/external-removal cleanup, one drop-table roll per death, boss runtime phases/boss bars, and optional public-contract NexusSkills/NexusCombat integration. It does not implement advanced AI, dungeons, persistent mob storage, startup PDC entity rediscovery, database persistence, commands/permissions/reload command, rendering/model providers, loot redesign, MythicMobs/MMOItems/ModelEngine integration, real-player visual staging or production deployment. Existing NexusCombat/NexusSkills public contracts and ADR-003 are unchanged.
