# NexusSkills Specification

**Status: Implemented (M1 foundation, 2026-12-19).**

NexusSkills is a separate deployable Paper plugin JAR (`nexus-skills`) that provides a reusable, bounded, declarative skill execution engine. It is a foundation for later mobs, bosses, items, players, quests and dungeon modules; it does not implement those modules and does not require MythicMobs or MMOItems.

- Module ID: `nexus-skills`
- Version: `0.1.0-SNAPSHOT` (M1)
- Public API: `io.github.zuyanh445.nexus.api.skills` in `nexus-api`; API version `0.1.0`
- Module metadata: `nexus-api: '>=0.1.0 <0.2.0'`, requires `nexus-core`
- Paper dependency: `NexusCore` with `load: BEFORE`, `required: true`, `join-classpath: true`
- Plugin data directory: `plugins/NexusSkills/`; skill YAML files are loaded from `plugins/NexusSkills/skills/*.yml`

## Architecture

Public contracts are Paper-free and live in `nexus-api` so other modules can compile against them with `compileOnly` and use the single API copy loaded by NexusCore.

- `SkillsApi`: public service registered in the NexusCore service registry under `ServiceKey` `nexus:skills`.
- `SkillEngine` (in `nexus-skills`): immutable catalog, registries, validation, execution pipeline, cooldowns, limits, delayed execution tracking and cancellation.
- `SkillLoader`: strict YAML parser and validator running on a dedicated background loader executor.
- `SkillEnvironment` / `SkillTarget` / `SkillScheduler`: Paper-free abstractions for world/entity operations, live target handles and server-thread scheduling. Paper adapters (`BukkitSkillEnvironment`, `BukkitSkillTarget`, `BukkitSkillScheduler`) live in `nexus-skills` and enforce server-thread access.
- `SkillsModule`: registers/unregisters `SkillsApi` with NexusCore and owns engine start/close during Paper plugin lifecycle.
- Extension registries: `TriggerRegistry`, `ConditionRegistry`, `TargetSelectorRegistry`, `ActionRegistry`.
- Internal actions `DelayAction` and `ChainAction`: control actions intercepted by the engine; they cannot execute arbitrary code.

The engine never evaluates JavaScript, scripts, reflection, or expressions from YAML. Skill definitions are parsed into typed Java objects and immutable lists.

## Execution pipeline and results

For a top-level invocation:

1. Check engine state; schedule work on the Paper server thread if invoked from another thread.
2. Look up the loaded skill and validate that the requested trigger is registered and matches the skill's trigger.
3. Check cooldown for `skillId|casterUuid` (or `skillId|-` when the caster is null). Cooldown is checked before caster/target resolution.
4. Check `invocation.targetIds().size()` against `limits.maxTargetsPerSelector()` (default `32`) before resolving the caster or any target UUID. Oversized lists fail immediately with `FAILED` and perform zero entity lookups. For valid lists, resolve optional caster and explicit target UUIDs, ignore invalid or missing entities, and de-duplicate UUIDs. Resolve execution location from the invocation, or from the caster when omitted.
5. Run the skill's target selector, keep valid targets, de-duplicate by UUID and cap to `maxTargetsPerSelector`.
6. Evaluate all conditions in order (logical AND). No conditions means the skill runs.
7. Set the cooldown (when configured) and run actions sequentially. If an action throws, execution stops with `FAILED`.

Result statuses (`SkillExecutionResult.Status`):

- `SUCCESS`: all actions completed; `message` is `null`.
- `SKIPPED`: conditions were not met or the top-level skill is on cooldown; no action ran. Conditions-false returns `"Conditions not met"`.
- `FAILED`: unknown skill/trigger, trigger mismatch, missing location, selector/condition/action error, missing chained skill, recursive chain, or a limit exceeded.
- `CANCELLED`: `cancelExecution` was accepted or NexusSkills disabled during execution.

Cooldown details:
- Stored in memory per `skillId|casterUuid` (or `-`), in server ticks (`SkillScheduler.currentTick()`).
- Applies to top-level API invocations only, not chained skills.
- Set after conditions pass and before actions run; it stays set even if a later action fails.
- Pruned for skills removed by a successful reload; all cooldowns are cleared on engine close. Cooldowns are not persisted across restarts.

Delayed execution and chaining:
- `DELAY` increments `actionsExecuted` and schedules the continuation of the current skill's remaining action list on the server thread without blocking or sleeping.
- `CHAIN` increments `actionsExecuted`, shares the action budget, increments chain depth and runs another loaded skill. The chained skill re-runs its own target selector and conditions using the parent's selected targets as its explicit target list. The parent skill continues after the chained skill finishes. If the chained skill's conditions are false, the parent continues.
- Recursion is rejected when a skill ID already appears in the current chain path. The top-level skill path starts with its own ID.
- `DELAY` and `CHAIN` count toward `maxActionsPerExecution`.

## Public API

Load `NexusApi` from Paper's `ServicesManager`, then require the skills service from the NexusCore service registry. Do not keep a `SkillsApi` reference after NexusSkills disables.

```java
NexusApi api = Bukkit.getServicesManager().load(NexusApi.class);
if (api == null) {
    return;
}
SkillsApi skills = api.services().require(SkillsApi.SERVICE_KEY);

SkillInvocation invocation = new SkillInvocation(
        "cast-1",                         // optional execution ID; regex [A-Za-z0-9][A-Za-z0-9_-]{0,63}
        "blaze-burst",                    // skill ID
        "MANUAL",                         // trigger name
        casterUuid,                       // optional caster UUID
        List.of(targetUuid),              // explicit target UUIDs for TARGET
        new SkillLocation("world", 0, 64, 0, 0f, 0f), // optional; derived from caster when null
        Map.of("power", 5));              // restricted scalar variables for extensions

skills.invoke(invocation).whenComplete((result, error) -> {
    if (error != null) {
        // log unexpected failure (engine closed, duplicate execution ID, or scheduler rejection)
        return;
    }
    if (result.status() == SkillExecutionResult.Status.FAILED) {
        // log result.message()
        return;
    }
    // schedule any Paper/Bukkit follow-up work on the server thread if needed
});

boolean cancelled = skills.cancelExecution("cast-1");

skills.reload().whenComplete((reload, error) -> {
    if (error != null) {
        // log reload failure
        return;
    }
    if (!reload.success()) {
        // log reload.errors(); previous catalog stays active
    }
});
```

Notes:
- `invoke` and `reload` return `CompletableFuture`. `invoke` may be called from any thread; world/entity/player operations always run on the Paper server thread.
- Do not block the Paper server thread waiting on `invoke` or `reload` (do not call `.get()` or `.join()` on the server thread). Delayed executions (`DELAY`) depend on the Paper scheduler continuing to tick, so blocking the server thread can stall or deadlock the execution until a timeout expires (or indefinitely without one).
- Completion callbacks (`whenComplete`, `thenAccept`, etc.) may run on whichever thread completes the future (for example the Paper server thread for scheduled executions, the `NexusSkills-Loader` background worker for `reload()`, or the caller's thread when already completed). Schedule any Paper/Bukkit world, entity or player work onto the server thread (for example via `Bukkit.getScheduler().runTask(...)`) when not already on it, and guard against the calling plugin having been disabled.
- `SkillInvocation.targetIds()` accepts at most `skills.limits().maxTargetsPerSelector()` entries (default `32`). The engine checks the raw list size before resolving the caster or any target UUID and rejects oversized lists with `Status.FAILED` and zero entity lookups; valid lists ignore missing/invalid entities and de-duplicate UUIDs.
- `invoke` completes exceptionally with `IllegalStateException` when the engine is closed/not running, when the execution ID is already active, or when the server scheduler rejects the task.
- `cancelExecution` returns `true` when the execution was active and cancellation was accepted; it cancels pending delayed work.
- `SkillsApi.limits()`, `skills()`, `skill(id)`, and all registries are thread-safe. `skills()` returns an immutable snapshot.
- `SkillInvocation` accepts variables only with keys matching `[a-z][a-z0-9_-]{0,63}` and values of type `String`, `Boolean`, `Integer`, `Long`, `Double` or `Float` (finite numbers only).

Registering extension types (do this before loading definitions that use them):

```java
skills.actions().register("ANNOUNCE", (config, limits) -> context -> {
    // config contains YAML fields without "type"; parse strictly and throw SkillConfigException on bad input
    // context.environment() provides bounded Paper operations; run on the server thread
    context.environment().sendMessage(context.targets().get(0), "Hello");
});
```

Registry rules: type names match `[A-Z][A-Z0-9_]{0,63}`; duplicate registration throws `IllegalStateException`; registration after engine close throws `IllegalStateException`; factories run on the loader worker and must not call Paper APIs. See `ActionFactory`, `ConditionFactory`, `TargetSelectorFactory`, `TriggerRegistry`.

## YAML schema (schema-version 1)

Root fields are exactly `schema-version` and `skills`. Unknown fields are rejected at every level.

```yaml
schema-version: 1
skills:
  <skill-id>:
    trigger: MANUAL                  # required; must be registered
    cooldown-ticks: 40               # optional integer 0..72000, default 0
    conditions:                      # optional list, maximum 32 entries
      - type: CHANCE
        chance: 1.0
    target: NEARBY_ENTITIES          # required; must be registered
    target-options:                  # optional mapping, selector-specific
      radius: 6.0
      limit: 8
    actions:                         # required, at least 1, at most maxActionsPerExecution
      - type: PARTICLE
        particle: FLAME
```

Validation and limits:
- Skill IDs match `[a-z][a-z0-9-]{0,63}`; duplicate skill IDs across files are rejected.
- Type names for trigger/condition/selector/action match `[A-Z][A-Z0-9_]{0,63}`.
- Only `*.yml` files directly in the skills directory are loaded, sorted by file name.
- Loader limits: at most 64 files, 64 KiB per file, 64K code points, 20 collection aliases, 256 skills total, 32 conditions per skill.
- SnakeYAML Engine rejects duplicate keys, multiple YAML documents and empty documents. YAML is parsed as plain Java values only.
- Errors have the form `file: skill 'id': field: message` (for example `broken.yml: skill 'broken': actions[0].type: unknown action type 'NOT_A_REAL_ACTION'`). File-level errors omit the skill when no skill is known.
- `actions` must contain at least one action and must not exceed `SkillLimits.maxActionsPerExecution()` (default 64).
- `CHAIN.skill` must reference a skill present in the same candidate load set.
- A reload is all-or-nothing. If any file has an error, `success` is `false`, `skillCount` is the previous active count, and the previous catalog remains active. The initial load has an empty last-known-good catalog.

### Built-in trigger

| Type | Fields | Behavior |
|---|---|---|
| `MANUAL` | none | Only built-in trigger; skills are invoked directly through `SkillsApi.invoke`. Event-driven trigger wiring is not implemented in M1. |

### Built-in conditions

All conditions are evaluated in order and must all pass. Health conditions pass when any selected target is valid, alive and matches the comparison.

| Type | Fields | Behavior |
|---|---|---|
| `ALWAYS` | none | Always true. |
| `CHANCE` | `chance` required number `0.0..1.0` | True when `context.random().nextDouble() < chance`; 0 is false, 1 is true without rolling. |
| `TARGET_EXISTS` | none | True when the selected target list is not empty. |
| `HEALTH_BELOW` | `health` required number `0.01..1000000.0` | True when any valid living target has health strictly below `health`. |
| `HEALTH_ABOVE` | `health` required number `0.01..1000000.0` | True when any valid living target has health strictly above `health`. |

### Built-in target selectors

The engine always filters invalid targets, de-duplicates by UUID and caps the result to `maxTargetsPerSelector`.

| Type | `target-options` | Behavior |
|---|---|---|
| `SELF` | none | The resolved caster, or empty when there is no valid caster. |
| `TARGET` | none | Explicit invocation target UUIDs that resolve to valid entities, in invocation order (raw invocation list size is limited to `maxTargetsPerSelector` before entity resolution). |
| `NEARBY_ENTITIES` | `radius` required `0.5..64`; `limit` optional integer, default `min(10, maxTargetsPerSelector)`, range `1..maxTargetsPerSelector` | Entities in the radius box around the execution location, excluding the caster, sorted by distance then UUID, capped to `limit`. |
| `PLAYERS_NEARBY` | same as `NEARBY_ENTITIES` | Same search restricted to players. |

### Built-in actions

Targeted actions iterate over the selected target list and apply to each valid eligible target. `PARTICLE` and `SOUND` execute once at the execution location. Unknown fields, wrong types and out-of-range values are rejected at load time.

| Type | Fields | Behavior |
|---|---|---|
| `MESSAGE` | `text` required string, 1..512 characters, non-blank, no control characters | Sends plain text to each valid player target. Non-player targets are ignored. |
| `DAMAGE` | `amount` required number `0.01..1000000.0` | Damages each valid alive target. |
| `HEAL` | `amount` required number `0.01..1000000.0` | Heals each valid alive target. |
| `POTION` | `effect` required resource key (`speed` or `minecraft:speed`, pattern `(?:[a-z0-9_.-]+:)?[a-z0-9_./-]{1,120}`); `duration` required integer `1..72000` ticks; `amplifier` optional integer `0..255`, default `0` | Applies a potion effect to each valid alive target. Unknown effect keys fail at runtime. |
| `PARTICLE` | `particle` required name matching `[A-Za-z][A-Za-z0-9_]{0,63}` (normalized uppercase); `count` optional `1..1000` default `1`; `offset-x`, `offset-y`, `offset-z` optional `-16..16` default `0`; `speed` optional `0..10` default `0` | Spawns particles at the execution location. Unknown particle names fail at runtime. |
| `SOUND` | `sound` required resource key (same key pattern as `POTION.effect`); `volume` optional `0..10` default `1.0`; `pitch` optional `0.5..2.0` default `1.0` | Plays a sound at the execution location with `SoundCategory.PLAYERS`. Unknown sound keys fail at runtime. |
| `TELEPORT` | `offset-x`, `offset-y`, `offset-z` optional `-1000000..1000000` default `0` | Teleports each valid target to `context.location() + offset`. All-zero offsets are a no-op but still count as an executed action. |
| `DELAY` | `ticks` required integer `1..maxDelayTicks` (default max `1200`) | Schedules the remaining actions without blocking the server thread. Counts against `maxPendingDelayedTasks`. |
| `CHAIN` | `skill` required skill ID matching the skill ID pattern | Runs another loaded skill with the parent's selected targets and re-runs its selector/conditions. Counts against chain depth and the shared action budget. |

## Execution limits

Default limits are immutable `SkillLimits.defaults()` values used by `NexusSkillsPlugin`; M1 has no configuration file for changing them.

| Limit | Default | Enforcement |
|---|---|---|
| Maximum chain depth | `8` | Runtime; `CHAIN` fails when depth below the top-level skill exceeds the limit. |
| Maximum actions per execution | `64` | Parser rejects longer action lists; runtime counts normal, `DELAY` and `CHAIN` actions across the whole execution and chain, including delayed continuations. |
| Maximum targets per selector | `32` | Explicit `SkillInvocation.targetIds()` raw count is checked before resolving the caster or any UUID (oversized lists fail with `FAILED`); selector `limit` and parser bound; engine caps and de-duplicates selector output. |
| Maximum pending delayed tasks | `128` | Engine-wide count of pending delayed continuations; exceeding it fails the execution. |
| Maximum delay duration | `1200` ticks | Parser rejects larger `DELAY.ticks`; maximum also bounded by `SkillLimits.maxDelayTicks()` when the engine is constructed. |

Each execution also tracks:
- Recursion path by skill ID, rejecting self and mutual chains.
- One action budget shared by parent and chained skills, including actions resumed after a `DELAY`.
- A pending delayed handle that is cancelled on `cancelExecution` and on engine close.
- Active execution IDs with duplicate rejection while an execution is active.

No engine path calls `Thread.sleep` or blocks the Paper server thread. File I/O and YAML parsing run on the bounded `NexusSkills-Loader` worker; Paper world/entity/player operations run on the server thread and Paper adapters throw if called from another thread.

## Reload and lifecycle

- `reload()` loads and validates every file on the background worker, then publishes the immutable catalog under a publish lock. Failed reloads keep the last-known-good catalog and report all validation errors.
- On successful reload, cooldown entries for skills no longer present are removed. Other cooldowns remain.
- `SkillsModule.start()` registers `SkillsApi` with NexusCore under `nexus:skills`, then starts asynchronous initial loading and logs the count or validation errors.
- `NexusSkillsPlugin.onEnable` requires `NexusApi` from Paper's `ServicesManager`; if missing, it logs an error and disables NexusSkills. It creates the engine with default limits, the Bukkit scheduler/environment and `ThreadLocalRandom`.
- `onDisable` calls `SkillsModule.close()`, which unregisters the service first (if registered) and then closes the engine: rejects new work, cancels all active executions and pending delayed handles, closes the loader executor with a bounded wait, clears the catalog and cooldowns, and closes all registries. Close is idempotent.
- M1 registers no commands, permissions, listeners or standalone scheduled tasks.

## Packaging

- `nexus-skills-0.1.0-SNAPSHOT.jar` is produced by the Shadow plugin as a separate deployable Paper plugin.
- `paper-plugin.yml` declares `NexusCore` as a required server dependency with `load: BEFORE` and `join-classpath: true`.
- `nexus-module.yml` declares `id: nexus-skills`, `version: 0.1.0-SNAPSHOT`, `nexus-api: '>=0.1.0 <0.2.0'`, `requires: [nexus-core]`.
- The JAR bundles SnakeYAML Engine 3.2 relocated to `io.github.zuyanh445.nexus.skills.libs.snakeyaml.engine`, plus third-party notices under `META-INF/third-party/`.
- It does not bundle `nexus-api` classes, Paper/Bukkit classes or SLF4J; Paper API is `compileOnly` and `nexus-api` is supplied by NexusCore through `join-classpath`.
- Core's runtime module metadata loader still validates only the bundled NexusCore descriptor; the NexusSkills descriptor is packaged and was validated offline with the same metadata parser, not dynamically loaded by NexusCore in M1.

## YAML examples

`docs/examples/skills/basic.yml`:

```yaml
schema-version: 1
skills:
  blaze-burst:
    trigger: MANUAL
    cooldown-ticks: 40
    conditions:
      - type: CHANCE
        chance: 1.0
      - type: TARGET_EXISTS
    target: NEARBY_ENTITIES
    target-options:
      radius: 6.0
      limit: 8
    actions:
      - type: PARTICLE
        particle: FLAME
        count: 20
        offset-x: 1.5
        offset-y: 1.0
        offset-z: 1.5
        speed: 0.05
      - type: SOUND
        sound: entity.blaze.shoot
        volume: 0.7
        pitch: 1.4
      - type: DAMAGE
        amount: 4.0
      - type: POTION
        effect: slowness
        duration: 100
        amplifier: 0
```

`docs/examples/skills/advanced.yml`:

```yaml
schema-version: 1
skills:
  mend-ally:
    trigger: MANUAL
    cooldown-ticks: 60
    conditions:
      - type: TARGET_EXISTS
      - type: HEALTH_BELOW
        health: 10.0
    target: TARGET
    actions:
      - type: MESSAGE
        text: "You are healed."
      - type: HEAL
        amount: 4.0
      - type: PARTICLE
        particle: HEART
        count: 8
      - type: SOUND
        sound: entity.player.levelup
      - type: DELAY
        ticks: 10
      - type: CHAIN
        skill: announce-mend
  announce-mend:
    trigger: MANUAL
    target: PLAYERS_NEARBY
    target-options:
      radius: 8.0
      limit: 10
    conditions:
      - type: ALWAYS
    actions:
      - type: MESSAGE
        text: "An ally was healed."
      - type: SOUND
        sound: block.note_block.bell
  blink-forward:
    trigger: MANUAL
    cooldown-ticks: 20
    target: SELF
    actions:
      - type: TELEPORT
        offset-x: 0.0
        offset-y: 0.0
        offset-z: 3.0
      - type: PARTICLE
        particle: PORTAL
        count: 20
```

The examples are reference files only; the plugin creates `plugins/NexusSkills/skills` and loads only files placed there. Copy examples into that folder to use them.

## Verification (2026-12-19)

- Full build: `./gradlew clean build --no-daemon --console=plain` on Java 25.0.5.1+2 passed. Tests: 28 `nexus-common`, 47 `nexus-core`, 34 `nexus-skills` = 109 passed, 0 failed/errored/skipped.
- `nexus-skills` tests cover strict YAML validation (missing/unknown fields, wrong types, ranges, unknown types, duplicate IDs, invalid chains, limits), valid/invalid definitions, built-in action execution and failure handling, condition evaluation (including deterministic `CHANCE` and health conditions), selectors, target/action/chain limits, recursive chains, delayed cancellation, shutdown cleanup, failed reload preserving last-known-good definitions, cooldowns and concurrent invocation.
- JAR verification: `nexus-skills/build/libs/nexus-skills-0.1.0-SNAPSHOT.jar` is 410K, 311 entries, 257 classes; contains relocated SnakeYAML Engine and third-party notices, expanded `paper-plugin.yml` and `nexus-module.yml`; contains zero `io/github/zuyanh445/nexus/api/` classes, zero unrelocated `org/snakeyaml/` entries, and zero Paper/Bukkit/SLF4J classes.
- Disposable staging: local Paper 26.3-277 (`26.3.build.277-stable`) on Java 25.0.5.1+2, bound to `127.0.0.1:25599`. NexusCore 0.1.0-SNAPSHOT and NexusSkills 0.1.0-SNAPSHOT loaded together. A temporary external probe plugin (not part of this repository) confirmed `NexusApi` came from `plugins/NexusCore.jar` and `SkillsApi` came from `plugins/NexusSkills.jar` via `join-classpath`, and that `nexus:skills` resolved through the NexusCore registry.
  - Initial load: 6 skill definitions (`basic.yml`, `advanced.yml` and a staging file).
  - `staging-effects` (`SOUND` `entity.player.levelup`, `DELAY` 5, `PARTICLE` `FLAME`): `SUCCESS`, `actions=3`.
  - `staging-entity` (`DAMAGE` 2, `POTION` speed 100 ticks amplifier 0, `TELEPORT` offset-x 1) on a spawned Zombie: `SUCCESS`, `actions=3`, `targets=1`; health `20.0 -> 18.0`, speed effect present, entity moved `2.915` blocks.
  - Invalid reload with `broken.yml` containing `NOT_A_REAL_ACTION`: `success=false`, `count=6`, `errors=[broken.yml: skill 'broken': actions[0].type: unknown action type 'NOT_A_REAL_ACTION']`; previous 6 skills remained active. After removing the file, reload succeeded with 6 skills.
  - `stop` logged `NexusSkills disabled.` and `NexusCore runtime stopped cleanly`; no Nexus errors were logged.

## Known limitations

- Only the `MANUAL` trigger exists; event-driven triggers (mob death, item use, player join, etc.) are not wired in M1.
- Public API invoke/cancel/reload are asynchronous; there are no plugin commands or permissions to invoke skills from the console or in game.
- Limits are fixed defaults (`SkillLimits.defaults()`) in `NexusSkillsPlugin`; no limits configuration is exposed in M1.
- Cooldowns are in-memory only per (skill, caster) and reset on restart. There are no global cooldown, cooldown tags or persisted cooldowns.
- Built-in actions do not interpolate variables or placeholders; `SkillInvocation` variables are available only to custom extension actions/conditions/selectors.
- `MESSAGE` is plain text; there is no MiniMessage, placeholder or color processing. `PARTICLE` and `SOUND` execute at the execution location, not per target. `TELEPORT` is destination-offset based from the execution location, not target-relative.
- `CHAIN` requires the target skill to exist at load time and shares the top-level action budget; no conditional branching, loops or sequences beyond flat action lists and `CHAIN`.
- Runtime failures for unknown particle/sound/potion keys and non-applicable target types fail the execution with `FAILED`; M1 has no compile-time registry validation against Paper's particle/sound/effect registries.
- Extension types are in-memory; register them before reloading definitions that use them. Registrations are cleared on shutdown.
- Module metadata (`nexus-module.yml`) is packaged and validated offline but not dynamically loaded from separate module JARs by NexusCore in M1.
- No MythicMobs/MMOItems compatibility or integration is implemented or claimed.
- Staging did not test a real player connection; player-only `MESSAGE` and in-game visual/audio behavior were verified by unit tests with fakes, while real Paper entity/effect/teleport operations were verified on a spawned Zombie.
