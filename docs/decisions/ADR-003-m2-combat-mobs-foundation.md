# ADR-003: M2 Combat and Mob Foundation

- Status: Accepted for M2 implementation
- Date: 2026-12-19
- Scope: NexusCombat first, then NexusMobs on the finalized combat/skills contracts

## Context

M0 provides NexusCore and the shared Paper-free API. M1 provides a bounded, declarative NexusSkills engine. The next gameplay milestone needs a consistent damage model before custom mobs and bosses can safely consume it.

Implementing mobs and combat as one tightly coupled module would make damage rules difficult to reuse from items, skills, players and future RPG systems. The modules therefore remain separate deployable plugins with narrow public contracts.

## Decision

### 1. Delivery order

M2 is split into two implementation gates:

1. **M2a — NexusCombat foundation.** Implement and test the public damage contracts, deterministic calculator, modifier ordering, result model and Paper application adapter.
2. **M2b — NexusMobs foundation.** Implement custom mob definitions, spawning/tracking, attributes/equipment, death/drop handling and one basic boss phase flow. Consume NexusCombat and NexusSkills through their public service APIs only.

NexusMobs must not be implemented against guessed or private NexusCombat internals. M2b starts only after M2a's public contract is reviewed and merged.

### 2. Module boundaries

- nexus-combat is a separate Paper plugin JAR.
- nexus-mobs is a separate Paper plugin JAR.
- Both compile against Paper API as compileOnly and shared Nexus API contracts as compileOnly.
- Both declare a required NexusCore Paper plugin dependency with the established join-classpath contract.
- NexusMobs may declare optional runtime dependencies on NexusCombat and NexusSkills. It must still load when either optional module is absent; features requiring a missing service must report a clear unavailable capability rather than fail plugin startup.
- No gameplay module takes a Gradle dependency on nexus-core, and no module accesses another module's implementation classes.

### 3. Combat domain model

The public combat API must be Paper-free and use immutable request/result/value objects. It must distinguish requested/base damage, calculated damage after modifiers and mitigation, damage accepted by the application layer, and damage actually applied where Paper exposes a reliable value.

A damage request carries stable source/target identifiers, a validated finite non-negative base amount, a namespaced damage type and explicit context/flags. It must not carry live Bukkit objects across threads.

The calculation pipeline is deterministic and has an explicitly documented order:

1. Validate request and profile.
2. Resolve base damage.
3. Apply ordered additive modifiers.
4. Apply ordered multiplicative modifiers.
5. Resolve critical strike, when enabled by request/profile.
6. Apply target mitigation/resistance and penetration.
7. Apply configured lower/upper bounds.
8. Produce an immutable calculation result and diagnostic trace.

The exact ordering of critical versus other modifiers must be locked by tests and documented before public release. Do not silently depend on HashMap iteration order. Each modifier has a stable ID, priority/order and explicit stacking policy. Invalid, NaN, infinite and out-of-range values are rejected or safely bounded at the API boundary.

Calculation and application are separate operations. Pure calculation must not mutate entities or invoke Bukkit. The Paper adapter owns server-thread application and must account for cancelled events, invulnerability frames, entity validity and Paper's damage event semantics. Never apply damage twice by both calling an API and re-emitting an equivalent event.

### 4. Events and extensibility

Expose narrow, typed, immutable contracts for pre-application inspection/cancellation and post-application results using the existing NexusCore event/service conventions. Event dispatch must not permit mutation of internal calculator state. Listener ordering and cancellation semantics must be deterministic.

Custom damage types and modifiers are registered through validated registries. Registration is rejected after module shutdown. Configuration is parsed and validated off-thread; publication is atomic and failed reloads retain the last-known-good snapshot.

### 5. NexusMobs integration constraints

NexusMobs owns mob definitions and runtime lifecycle, not the shared damage formula. It stores stable mob identity and definition IDs in PDC, with runtime indexes treated as rebuildable caches.

Mobs MVP must validate namespaced definitions before publishing them; spawn a configured vanilla base entity with bounded attributes/equipment; track spawned entities and clean runtime state on death, unload, removal and plugin shutdown; use PDC as authoritative identity; invoke NexusSkills through SkillsApi; use NexusCombat when available, with a documented vanilla fallback or disabled combat-dependent feature when unavailable; bound spawn counts, per-tick work, target scans and phase transitions; and make boss phase transitions explicit and idempotent.

### 6. Persistence and threading

Authored mob definitions remain YAML. Runtime entity identity is stored in PDC. Persistent player/world progression is out of scope for this M2 foundation.

Database and file I/O stays asynchronous. Bukkit/Paper world and entity operations run on the correct server/entity scheduler. No blocking waits, sleeps or unbounded queues on the server thread.

### 7. Compatibility

NexusCombat and NexusMobs must work without MythicMobs or MMOItems. Third-party adapters remain optional. Migration tooling may import only documented, supported configuration subsets and must report unsupported mechanics rather than silently approximating them.

## M2a acceptance criteria

- A standalone nexus-combat JAR loads with NexusCore on the supported staging Paper build.
- Public combat contracts contain no Paper/Bukkit types.
- Unit tests cover modifier order, stacking, critical calculation, mitigation, penetration, caps, invalid numeric inputs, cancellation and deterministic results.
- Paper integration tests cover invalid/removed targets, event cancellation, invulnerability-frame behavior and prevention of double application.
- Service registration and cleanup follow the NexusCore lifecycle; no stale service remains after disable.
- Reload is atomic and retains last-known-good configuration after validation failure.
- CI builds all modules and runs the full test suite.

## M2b acceptance criteria

- A standalone nexus-mobs JAR loads with NexusCore; optional integrations are independently detected.
- Definitions validate strictly and reload atomically.
- Spawned entities receive stable PDC identity and are cleaned up across lifecycle events.
- A basic boss phase transition is deterministic and cannot loop indefinitely.
- At least one mob skill invokes NexusSkills through its public API.
- Combat integration uses only the public NexusCombat service and passes staging tests.
- Spawn, target scan, phase and task limits are covered by tests.

## Consequences

This creates a small sequencing cost: Mobs waits for Combat's public contract. In return, combat remains reusable and independently testable, while Mobs avoids coupling to implementation details. The M2 milestone is considered complete only when both gates pass their staging acceptance criteria.