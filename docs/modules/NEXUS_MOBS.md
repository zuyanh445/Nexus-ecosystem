# NexusMobs Specification

**Status: M2.2-1 (NexusMobs public API and Paper-free core) implemented and verified locally on 2026-12-29; pending independent review and owner acceptance. M2.2-2 (Paper runtime adapter: spawning, PDC identity, listeners, scheduling, boss bars and optional service integration) remains Planned and is blocked on M2.2-1 acceptance. Evidence is recorded below and in [TESTING_STRATEGY.md](../development/TESTING_STRATEGY.md) and [DEVELOPMENT_LOG.md](../development/DEVELOPMENT_LOG.md).**

NexusMobs provides custom mob and boss definitions, spawning, runtime identity, behavior orchestration, phases, equipment, drops and integration with NexusSkills and NexusCombat. M2.2-1 implements only the Paper-free foundation: public API contracts, the mob definition domain model, a strict versioned YAML loader and validator, whole-set atomic catalog reload with last-known-good preservation, a deterministic two-phase boss state machine, a bounded weighted drop-table roller with injectable randomness, and the standalone module scaffold. Paper entity spawning, PDC identity, Bukkit listeners and scheduler adapters are not part of M2.2-1.

## Module and dependency boundaries

- Module ID: `nexus-mobs`; separate deployable Paper plugin JAR.
- Requires NexusCore; compiles against Paper and `nexus-api` only (`compileOnly`); no Gradle dependency on `nexus-core`, `nexus-combat`, `nexus-skills`, `nexus-items`, MythicMobs or MMOItems.
- Bundles SnakeYAML Engine 3.2 relocated to `io.github.zuyanh445.nexus.mobs.libs.snakeyaml.engine`; the JAR contains no `nexus-api`, Paper/Bukkit, SLF4J or unrelocated SnakeYAML classes.
- `paper-plugin.yml`: main `io.github.zuyanh445.nexus.mobs.NexusMobsPlugin`, `api-version: '26.3'`, required server dependency `NexusCore` with `load: BEFORE` and `join-classpath: true`.
- `nexus-module.yml`: `schema-version: 1`, `id: nexus-mobs`, `version: 0.1.0-SNAPSHOT`, `nexus-api: '>=0.1.0 <0.2.0'`, `requires: [nexus-core]`, `optional: []`. Optional NexusCombat/NexusSkills integration is not wired in M2.2-1 and is not declared yet.
- Public contracts: `io.github.zuyanh445.nexus.api.mobs` in `nexus-api`, API version `0.1.0`.
- Service key: `MobsApi.SERVICE_KEY` = `nexus:mobs`.
- Data directory: `plugins/NexusMobs/`; mob definitions are loaded from `plugins/NexusMobs/mobs/*.yml`.
- Plugin lifecycle: `NexusMobsPlugin.onEnable` loads `NexusApi` from Paper's `ServicesManager`; if unavailable it logs an error and disables itself through Paper's plugin manager. `MobModule.start()` registers `MobsApi` under `nexus:mobs` and starts asynchronous initial loading on a bounded single-thread worker (`NexusMobs-Loader`). `onDisable` closes the service registration first, then closes the engine: reloads are rejected, the load executor closes with a bounded 1-second wait and the catalog is cleared. Close is idempotent and logs `NexusMobs disabled.`. M2.2-1 registers no commands, permissions, listeners, scheduled tasks, PDC data or database resources.

## Public API (`nexus-api`)

All public values are immutable Java records/enums/contracts with no Bukkit, Paper, World, Location or live entity references.

| Type | Purpose |
|---|---|
| `MobsApi` | Service contract: `definitions()`, `definition(id)`, `reload()`; `SERVICE_KEY` = `nexus:mobs` |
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
- All methods are safe from any thread. Callers must not block the Paper server thread waiting for the reload future.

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

## M2.2 scope split and limitations

M2.2-1 implements definitions, catalog reload, boss state contracts/state machine and drop-table contracts/roller. It does **not** implement:

- Paper entity spawning or despawning, chunk/entity validation or spawn caps.
- PDC identity, runtime entity indexes, listeners (`spawn`, `death`, `unload`, `remove`) or scheduler adapters.
- Applying attributes or equipment to live entities; item IDs are syntax-validated only.
- Boss bars, boss event hooks, timers or runtime phase application.
- NexusCombat integration, NexusSkills invocation, MythicMobs import/compatibility, NexusItems integration, database persistence, advanced AI, commands, permissions or production deployment.

M2.2-1 is reviewed independently; M2.2-2 remains planned and blocked on M2.2-1 acceptance. The target M2b runtime design remains: PDC is authoritative identity, runtime indexes are rebuildable caches, optional integrations use public service contracts only, and spawned entities are cleaned up across lifecycle events.

## Runtime identity and lifecycle (planned for M2.2-2)

- PDC is authoritative for Nexus mob ID, definition ID, runtime instance ID and schema version.
- Display name, lore and scoreboard tags are not authoritative identity.
- Runtime index is rebuilt/validated against loaded entities; stale references are pruned.
- Track spawn, chunk unload/load, death, despawn, entity removal and plugin shutdown.
- Do not persist Bukkit entity objects. Persist UUIDs and immutable snapshots only.
- Cleanup must not remove unrelated vanilla entities or entities owned by other plugins.

## Spawn and caps (planned for M2.2-2)

- Validate world, location, chunk state, entity type and permission/region policy before spawning.
- Enforce global, per-world and per-definition caps before entity creation.
- Bound batch spawn count and reject overload.
- Use correct Paper scheduler for entity/world work.
- Do not force-load chunks as a side effect of lookup or cleanup.

## Boss bars and runtime phases (planned for M2.2-2)

Boss bars are owned by NexusMobs and cleaned up on death, unload policy, removal and disable. Audience membership is bounded and refreshed without unbounded per-player tasks. Transitions are evaluated from snapshots and applied on the entity scheduler; invalid or missing skill references are reported during validation when NexusSkills is present.

## NexusCombat integration (planned for M2.2-2)

When NexusCombat is present, NexusMobs may assign a combat profile and submit explicit `DamageRequest` objects for mob-specific attacks. It must not manually duplicate armor/resistance calculation. If NexusCombat is absent, base vanilla mob behavior remains available; custom combat features are disabled with a clear diagnostic.

## NexusSkills integration (planned for M2.2-2)

When NexusSkills is present, NexusMobs may invoke loaded skills for spawn, phase entry/exit, timed abilities and death. Invocation remains asynchronous; callbacks must not block server threads and any Paper follow-up work must be scheduled correctly. Mobs must not assume that a skill invocation succeeded until its result completes.

## M2 MVP and exit criteria (target)

1. Load and validate a small set of custom mob definitions.
2. Spawn a configured vanilla-backed custom mob and attach PDC identity.
3. Apply bounded attributes and equipment.
4. Track death/removal/unload and clean runtime indexes.
5. Invoke one NexusSkills ability through the public service.
6. Assign a NexusCombat profile and exercise the public combat service when available.
7. Implement a two-phase boss state machine with a bounded transition test.
8. Generate a bounded vanilla drop table.
9. Verify clean plugin enable/disable and staging on the pinned Paper version.

Items 1, 7 (state machine) and 8 (drop roller) are implemented in M2.2-1 at the Paper-free foundation level. Items 2-6 and 9 at runtime level belong to M2.2-2. MythicMobs import and advanced AI are not part of the first M2 implementation.
