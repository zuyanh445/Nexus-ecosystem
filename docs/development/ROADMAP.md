# Development Roadmap

**Status: Planned; milestone-based, no calendar promises.**

## M0 — Core foundation (P0) — Implemented (2026-12-18)
Gradle multi-project build; pin verified Java/Paper versions; nexus-api/common/paper/core; plugin metadata/lifecycle; diagnostics; config validation; storage abstraction/SQLite smoke test; CI and unit tests.

Evidence: `./gradlew build` passed with 65 unit tests; NexusCore 0.1.0-SNAPSHOT loaded, enabled, answered `nexus status`, and stopped cleanly on local Paper 26.3-277 staging (Java 25.0.5.1+2). See `DEVELOPMENT_LOG.md` for commands and limitations.

## M1 — NexusSkills (P0) — Implemented (2026-12-19)
Paper-free public skills API; strict YAML schema/validation; trigger/condition/target/action registries; initial actions, conditions and selectors; cooldowns; bounded execution limits; delayed execution and cancellation; tests.

Evidence: `./gradlew clean build --no-daemon --console=plain` passed on Java 25.0.5.1+2 with 112 tests (28 `nexus-common`, 47 `nexus-core`, 37 `nexus-skills`); NexusSkills 0.1.0-SNAPSHOT loaded with NexusCore on Paper 26.3-277 staging and ran SOUND/DELAY/PARTICLE and DAMAGE/POTION/TELEPORT skills; invalid reload preserved the previous catalog; shutdown was clean. See `DEVELOPMENT_LOG.md` and `docs/modules/NEXUS_SKILLS.md`.

## M2 — NexusCombat + NexusMobs (P1) — In progress (2026-12-20)

M2 is split into two gates, M2a (M2.1) NexusCombat foundation and M2b (M2.2) NexusMobs foundation, to avoid building mobs against an unstable combat contract. The accepted authority is [ADR-003-m2-combat-mobs-foundation.md](../decisions/ADR-003-m2-combat-mobs-foundation.md); the former duplicate pipeline draft is now non-authoritative [M2-COMBAT-PIPELINE-IMPLEMENTATION-NOTES.md](../decisions/M2-COMBAT-PIPELINE-IMPLEMENTATION-NOTES.md).

### M2a (M2.1) — NexusCombat foundation — Implemented (2026-12-20; M2a acceptance completed 2026-12-22; pre-application veto and lower-bound follow-up verified 2026-12-23; duplicate-key normalization follow-up 2026-12-27; custom-type duplicate test PR #12 verified 2026-12-28 — PR #12 remains open and unmerged pending review and owner approval)
- Paper-free damage request/result/profile contracts in `nexus-api`, including opt-in critical strikes and request penetration with compatibility constructor overloads.
- Deterministic pure damage calculation with stable modifier ordering, critical stage between multiplicative modifiers and mitigation, penetration-aware armor/resistance, caps and finite-value validation.
- Separate Paper application adapter with correlated event capture, listener modification/cancellation handling, honest no-event/no-health-loss outcomes, at-most-once dispatch and double-application prevention.
- Strict YAML combat profiles (including optional critical configuration) and last-known-good reload.
- Unit tests, service lifecycle tests and Paper staging tests.

Evidence (old — PR #10, merged, not validation of the follow-up commit): `./gradlew clean build --no-daemon --console=plain` passed on Java 25.0.5.1+2 with 244 tests (28 `nexus-common`, 47 `nexus-core`, 37 `nexus-skills`, 132 `nexus-combat`; 0 failed/errored/skipped); targeted `./gradlew :nexus-combat:test --rerun-tasks --no-daemon --console=plain` passed all 132. Old disposable Paper 26.3-277 staging on head `41ac8d6` with NexusCore loaded NexusCombat and completed 60 probe checks (`failures=0`, exit code 0, no errors). PR #10 merged into `main` as merge commit `04460c9`; CI workflow `CI` run [51550957493](https://github.com/zuyanh445/Nexus-ecosystem/actions/runs/51550957493) completed `success` on pre-merge head `41ac8d6`, and CI run [52125524512](https://github.com/zuyanh445/Nexus-ecosystem/actions/runs/52125524512) completed `success` on `04460c9`.

Evidence (new — open PR #12, unmerged, contains `a034a9c`): new code/test commit `3558802021bd1c233221194496a9ecd75233784f` adds the custom-type duplicate negative test. `./gradlew clean build --no-daemon --console=plain` on `3558802` passed on Java 25.0.5.1+2 in 55s with **245 tests** (28 `nexus-common`, 47 `nexus-core`, 37 `nexus-skills`, 133 `nexus-combat`; 0 failed/errored/skipped); targeted `./gradlew :nexus-combat:test --rerun-tasks --no-daemon --console=plain` passed all 133 in 13s. Separate `nexus-combat-0.1.0-SNAPSHOT.jar` built from `3558802` is 413,086 bytes (307 entries, 252 classes), SHA-256 `06a977e4ec73d5c10a025f165f1b74d5ecacc306fb42458ac0a9f6d8b9bb339e` (same bytes as `a034a9c` because only tests/docs changed), with relocated SnakeYAML Engine, no `nexus-api`/Paper/Bukkit/SLF4J/unrelocated SnakeYAML classes, and validated `paper-plugin.yml`/`nexus-module.yml` metadata. PR #12 `pull_request` CI run [52247460097](https://github.com/zuyanh445/Nexus-ecosystem/actions/runs/52247460097) completed `success` on commit `3558802` (2026-12-28). Fresh Paper 26.3-277 staging on that JAR (SHA-256 verified; Java 25.0.5.1+2; `127.0.0.1:25599`; NexusCore, `staging.yml`, reset `floor.yml` `min-damage 6.0`/`max-damage 100.0`, temporary external probe) returned `STAGING PROBE COMPLETE failures=0 ok=60`, exit code 0, no server errors and clean shutdown (`NexusCombat disabled.`, `NexusCore runtime stopped cleanly`, `NexusCore disabled.`). `NEXUS_CUSTOM` is calculation-only; `apply()` rejects it. See [NEXUS_COMBAT.md](../modules/NEXUS_COMBAT.md) and `DEVELOPMENT_LOG.md`.

### M2b (M2.2) — NexusMobs foundation — Planned
- Strict custom mob definitions and bounded spawning.
- PDC identity and runtime lifecycle tracking.
- Attributes, equipment and vanilla drop tables.
- Optional NexusCombat and NexusSkills service integration.
- Two-phase boss state machine, bounded transition processing and cleanup tests.

M2 exit: clean build, all tests pass, separate NexusCombat and NexusMobs JARs load with NexusCore on staging, combat application semantics are verified, a configured mob spawns and cleans up, a boss phase transition works, and optional Skills/Combat integration is verified.

M2a NexusCombat verification is complete; PR #10 merged into `main` as merge commit `04460c9` (old evidence: CI run 52125524512 passed on `04460c9`; pre-merge run 51550957493 passed on `41ac8d6`). The post-merge follow-up is in open PR #12 (`feature/m2-combat-followup`, contains `a034a9c`; new evidence at `3558802`: CI run 52247460097 passed and fresh Paper 26.3 staging passed 60/60 checks on JAR 413,086 bytes SHA-256 `06a977e4ec73d5c10a025f165f1b74d5ecacc306fb42458ac0a9f6d8b9bb339e`) and remains unmerged pending independent review and owner approval. M2b (M2.2) NexusMobs remains Planned and NexusMobs is not implemented. The M2 contract baseline is in `docs/modules/NEXUS_COMBAT.md` and `docs/modules/NEXUS_MOBS.md`.

## M3 — NexusItems (P2)
Item registry, PDC identity, stats/rarity, Skills abilities, persistence tests.

## M4 — Compatibility/migration (P2)
MythicMobs/MMOItems feature inventories, versioned adapters, migrator, fixtures/matrix and staged coexistence guide.

## M5 — Expansion (P3)
NexusEnchant, RPG, Dungeons, Quest, HUD and Models.

No milestone is complete until acceptance criteria, tests, docs and limitations are recorded. Production rollout requires backup, staging validation and owner approval.
