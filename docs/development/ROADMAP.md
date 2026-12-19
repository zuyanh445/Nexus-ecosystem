# Development Roadmap

**Status: Planned; milestone-based, no calendar promises.**

## M0 — Core foundation (P0) — Implemented (2026-12-18)
Gradle multi-project build; pin verified Java/Paper versions; nexus-api/common/paper/core; plugin metadata/lifecycle; diagnostics; config validation; storage abstraction/SQLite smoke test; CI and unit tests.
Exit: clean build, tests pass, Core starts/stops on staging server.

Evidence: `./gradlew build` passed with 65 unit tests; NexusCore 0.1.0-SNAPSHOT loaded, enabled, answered `nexus status`, and stopped cleanly on local Paper 26.3-277 staging (Java 25.0.5.1+2). See `DEVELOPMENT_LOG.md` for commands and limitations.

## M1 — NexusSkills (P0) — Implemented (2026-12-19)
Paper-free public skills API; strict YAML schema/validation; trigger/condition/target/action registries; initial actions, conditions and selectors; cooldowns; bounded execution limits; delayed execution and cancellation; tests.
Exit: clean build, tests pass, separate NexusSkills JAR loads with NexusCore on staging, a skill executes real Paper actions, invalid reload keeps last-known-good, shutdown cleans up.

Evidence: `./gradlew clean build --no-daemon --console=plain` passed on Java 25.0.5.1+2 with 109 tests (28 `nexus-common`, 47 `nexus-core`, 34 `nexus-skills`); NexusSkills 0.1.0-SNAPSHOT loaded with NexusCore on Paper 26.3-277 staging and ran SOUND/DELAY/PARTICLE and DAMAGE/POTION/TELEPORT skills; invalid reload preserved 6 active skills; shutdown was clean. See `DEVELOPMENT_LOG.md` and `docs/modules/NEXUS_SKILLS.md` for details and limitations.

## M2 — NexusCombat + NexusMobs (P1)
Damage pipeline; mob definitions/tracking; boss phases/bar; Skills integration; drops/spawn rules.

## M3 — NexusItems (P2)
Item registry, PDC identity, stats/rarity, Skills abilities, persistence tests.

## M4 — Compatibility/migration (P2)
MythicMobs/MMOItems feature inventories, versioned adapters, migrator, fixtures/matrix and staged coexistence guide.

## M5 — Expansion (P3)
NexusEnchant, RPG, Dungeons, Quest, HUD and Models.

No milestone is complete until acceptance criteria, tests, docs and limitations are recorded. Production rollout requires backup, staging validation and owner approval.
