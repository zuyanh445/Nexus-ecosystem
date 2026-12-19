# Development Roadmap

**Status: Planned; milestone-based, no calendar promises.**

## M0 — Core foundation (P0) — Implemented (2026-12-18)
Gradle multi-project build; pin verified Java/Paper versions; nexus-api/common/paper/core; plugin metadata/lifecycle; diagnostics; config validation; storage abstraction/SQLite smoke test; CI and unit tests.

Evidence: `./gradlew build` passed with 65 unit tests; NexusCore 0.1.0-SNAPSHOT loaded, enabled, answered `nexus status`, and stopped cleanly on local Paper 26.3-277 staging (Java 25.0.5.1+2). See `DEVELOPMENT_LOG.md` for commands and limitations.

## M1 — NexusSkills (P0) — Implemented (2026-12-19)
Paper-free public skills API; strict YAML schema/validation; trigger/condition/target/action registries; initial actions, conditions and selectors; cooldowns; bounded execution limits; delayed execution and cancellation; tests.

Evidence: `./gradlew clean build --no-daemon --console=plain` passed on Java 25.0.5.1+2 with 112 tests (28 `nexus-common`, 47 `nexus-core`, 37 `nexus-skills`); NexusSkills 0.1.0-SNAPSHOT loaded with NexusCore on Paper 26.3-277 staging and ran SOUND/DELAY/PARTICLE and DAMAGE/POTION/TELEPORT skills; invalid reload preserved the previous catalog; shutdown was clean. See `DEVELOPMENT_LOG.md` and `docs/modules/NEXUS_SKILLS.md`.

## M2 — NexusCombat + NexusMobs (P1) — In progress (2026-12-19)

M2 is split into two implementation gates to avoid building mobs against an unstable combat contract:

### M2.1 — NexusCombat foundation
- Paper-free damage request/result/profile contracts in `nexus-api`.
- Deterministic pure damage calculation with stable modifier ordering, caps and finite-value validation.
- Separate Paper application adapter and truthful applied-result semantics.
- Strict YAML combat profiles and last-known-good reload.
- Unit tests, service lifecycle tests and Paper staging tests.

### M2.2 — NexusMobs foundation
- Strict custom mob definitions and bounded spawning.
- PDC identity and runtime lifecycle tracking.
- Attributes, equipment and vanilla drop tables.
- Optional NexusCombat and NexusSkills service integration.
- Two-phase boss state machine, bounded transition processing and cleanup tests.

M2 exit: clean build, all tests pass, separate NexusCombat and NexusMobs JARs load with NexusCore on staging, combat application semantics are verified, a configured mob spawns and cleans up, a boss phase transition works, and optional Skills/Combat integration is verified.

The M2 contract baseline is in `docs/modules/NEXUS_COMBAT.md` and `docs/modules/NEXUS_MOBS.md`. These documents define intended behavior; they do not claim implementation exists.

## M3 — NexusItems (P2)
Item registry, PDC identity, stats/rarity, Skills abilities, persistence tests.

## M4 — Compatibility/migration (P2)
MythicMobs/MMOItems feature inventories, versioned adapters, migrator, fixtures/matrix and staged coexistence guide.

## M5 — Expansion (P3)
NexusEnchant, RPG, Dungeons, Quest, HUD and Models.

No milestone is complete until acceptance criteria, tests, docs and limitations are recorded. Production rollout requires backup, staging validation and owner approval.