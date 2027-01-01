# Development Roadmap

**Status: Planned; milestone-based, no calendar promises.**

## M0 — Core foundation (P0) — Implemented (2026-12-18)
Gradle multi-project build; pin verified Java/Paper versions; nexus-api/common/paper/core; plugin metadata/lifecycle; diagnostics; config validation; storage abstraction/SQLite smoke test; CI and unit tests.

Evidence: `./gradlew build` passed with 65 unit tests; NexusCore 0.1.0-SNAPSHOT loaded, enabled, answered `nexus status`, and stopped cleanly on local Paper 26.3-277 staging (Java 25.0.5.1+2). See `DEVELOPMENT_LOG.md` for commands and limitations.

## M1 — NexusSkills (P0) — Implemented (2026-12-19)
Paper-free public skills API; strict YAML schema/validation; trigger/condition/target/action registries; initial actions, conditions and selectors; cooldowns; bounded execution limits; delayed execution and cancellation; tests.

Evidence: `./gradlew clean build --no-daemon --console=plain` passed on Java 25.0.5.1+2 with 112 tests (28 `nexus-common`, 47 `nexus-core`, 37 `nexus-skills`); NexusSkills 0.1.0-SNAPSHOT loaded with NexusCore on Paper 26.3-277 staging and ran SOUND/DELAY/PARTICLE and DAMAGE/POTION/TELEPORT skills; invalid reload preserved the previous catalog; shutdown was clean. See `DEVELOPMENT_LOG.md` and `docs/modules/NEXUS_SKILLS.md`.

## M2 — NexusCombat + NexusMobs (P1) — In progress (2026-12-20; M2a implemented and accepted; M2.2-1 implemented 2026-12-29 pending review; M2.2-2 implemented 2026-12-31 pending review)

M2 is split into two gates, M2a (M2.1) NexusCombat foundation and M2b (M2.2) NexusMobs foundation, to avoid building mobs against an unstable combat contract. The accepted authority is [ADR-003-m2-combat-mobs-foundation.md](../decisions/ADR-003-m2-combat-mobs-foundation.md); the former duplicate pipeline draft is now non-authoritative [M2-COMBAT-PIPELINE-IMPLEMENTATION-NOTES.md](../decisions/M2-COMBAT-PIPELINE-IMPLEMENTATION-NOTES.md).

### M2a (M2.1) — NexusCombat foundation — Implemented (2026-12-20; M2a acceptance completed 2026-12-22; pre-application veto and lower-bound follow-up verified 2026-12-23; duplicate-key normalization follow-up 2026-12-27; custom-type duplicate test PR #12 verified 2026-12-28 and merged as `4098058` — M2.1 implemented and accepted)
- Paper-free damage request/result/profile contracts in `nexus-api`, including opt-in critical strikes and request penetration with compatibility constructor overloads.
- Deterministic pure damage calculation with stable modifier ordering, critical stage between multiplicative modifiers and mitigation, penetration-aware armor/resistance, caps and finite-value validation.
- Separate Paper application adapter with correlated event capture, listener modification/cancellation handling, honest no-event/no-health-loss outcomes, at-most-once dispatch and double-application prevention.
- Strict YAML combat profiles (including optional critical configuration) and last-known-good reload.
- Unit tests, service lifecycle tests and Paper staging tests.

Evidence (old — PR #10, merged, not validation of the follow-up commit): `./gradlew clean build --no-daemon --console=plain` passed on Java 25.0.5.1+2 with 244 tests (28 `nexus-common`, 47 `nexus-core`, 37 `nexus-skills`, 132 `nexus-combat`; 0 failed/errored/skipped); targeted `./gradlew :nexus-combat:test --rerun-tasks --no-daemon --console=plain` passed all 132. Old disposable Paper 26.3-277 staging on head `41ac8d6` with NexusCore loaded NexusCombat and completed 60 probe checks (`failures=0`, exit code 0, no errors). PR #10 merged into `main` as merge commit `04460c9`; CI workflow `CI` run [51550957493](https://github.com/zuyanh445/Nexus-ecosystem/actions/runs/51550957493) completed `success` on pre-merge head `41ac8d6`, and CI run [52125524512](https://github.com/zuyanh445/Nexus-ecosystem/actions/runs/52125524512) completed `success` on `04460c9`.

Evidence (follow-up PR #12 — merged into `main` as merge commit `409805894cf52c905d30c5b4735a4706311dd528`; M2.1 accepted, contains `a034a9c`): new code/test commit `3558802021bd1c233221194496a9ecd75233784f` adds the custom-type duplicate negative test. `./gradlew clean build --no-daemon --console=plain` on `3558802` passed on Java 25.0.5.1+2 in 55s with **245 tests** (28 `nexus-common`, 47 `nexus-core`, 37 `nexus-skills`, 133 `nexus-combat`; 0 failed/errored/skipped); targeted `./gradlew :nexus-combat:test --rerun-tasks --no-daemon --console=plain` passed all 133 in 13s. Separate `nexus-combat-0.1.0-SNAPSHOT.jar` built from `3558802` is 413,086 bytes (307 entries, 252 classes), SHA-256 `06a977e4ec73d5c10a025f165f1b74d5ecacc306fb42458ac0a9f6d8b9bb339e` (same bytes as `a034a9c` because only tests/docs changed), with relocated SnakeYAML Engine, no `nexus-api`/Paper/Bukkit/SLF4J/unrelocated SnakeYAML classes, and validated `paper-plugin.yml`/`nexus-module.yml` metadata. PR #12 `pull_request` CI run [52247460097](https://github.com/zuyanh445/Nexus-ecosystem/actions/runs/52247460097) completed `success` on commit `3558802` (2026-12-28); PR #12 is now merged into `main` as `409805894cf52c905d30c5b4735a4706311dd528`. Fresh Paper 26.3-277 staging on that JAR (SHA-256 verified; Java 25.0.5.1+2; `127.0.0.1:25599`; NexusCore, `staging.yml`, reset `floor.yml` `min-damage 6.0`/`max-damage 100.0`, temporary external probe) returned `STAGING PROBE COMPLETE failures=0 ok=60`, exit code 0, no server errors and clean shutdown (`NexusCombat disabled.`, `NexusCore runtime stopped cleanly`, `NexusCore disabled.`). `NEXUS_CUSTOM` is calculation-only; `apply()` rejects it. See [NEXUS_COMBAT.md](../modules/NEXUS_COMBAT.md) and `DEVELOPMENT_LOG.md`.

### M2.2-1 — NexusMobs public API & Paper-free core — Implemented (2026-12-29; pending independent review and owner acceptance)
- Paper-free mob contracts in `nexus-api` (`MobsApi` under `nexus:mobs`, immutable definitions, boss phase/snapshot/config/result, drop table/entry/item/roll result contracts).
- Strict versioned YAML schema v1 (`plugins/NexusMobs/mobs/*.yml`) with documented entity allowlist, attribute IDs/bounds, equipment slots, vanilla item identifier format, drop/boss limits and bounded file/code-point/alias/error limits; unknown fields, duplicate YAML keys, malformed IDs, invalid values and duplicate mob IDs across files rejected.
- Whole-set atomic catalog reload with immutable snapshot publication and last-known-good preservation on failed reload.
- Deterministic, synchronized two-phase boss state machine (`PHASE_1 -> PHASE_2`, one maximum transition, snapshot-based, removed/inactive guards, idempotent repeated/same-tick evaluation).
- Bounded weighted drop-table roller (64 entries, 16 rolls, sorted stable ID order, with-replacement selection, injectable `DropRandomSource`, inclusive deterministic quantities, zero-weight/empty-table behavior).
- Separate `nexus-mobs` JAR scaffold: `paper-plugin.yml` NexusCore dependency (`load: BEFORE`, required, `join-classpath: true`), `nexus-module.yml` id `nexus-mobs` requires `nexus-core`, relocated SnakeYAML Engine, Paper-free core; no spawning/PDC/listeners/scheduler in this task.
- Evidence: `./gradlew clean build --no-daemon --console=plain` passed on Java 25.0.5.1+2 in 20s with 295 tests (9 `nexus-api`, 28 `nexus-common`, 47 `nexus-core`, 37 `nexus-skills`, 133 `nexus-combat`, 41 `nexus-mobs`; 0 failed/errored/skipped); `nexus-mobs-0.1.0-SNAPSHOT.jar` 373,512 bytes, 291 entries, 236 classes, SHA-256 `e67cd4df1b71a3cd86c3ea577bb08dd729d091b05d0ae77b2e4192f2e8eb92f4`, 0 bundled `nexus-api`/Paper/Bukkit/SLF4J/unrelocated SnakeYAML classes; offline module metadata validation `VALIDATION_ERRORS=[]`; examples `nexus:zombie_scout` and `nexus:bone_colossus` validated. CI result is recorded in the PR handoff. Paper staging runtime checks are not part of M2.2-1 and belong to M2.2-2.

### M2.2-2 — NexusMobs Paper runtime adapter — Implemented (2026-12-31; branch `feature/m2-mobs-runtime`, pending independent review and owner acceptance)
- Strict custom mob spawning/despawning and bounded limits (defaults: 256 active total, 64 per definition, 128 per world, 32 pending operations), rejection reasons, atomic registry checks and partial-entity cleanup.
- PDC identity (`nexusmobs:mob_definition`, `nexusmobs:mob_instance`, `nexusmobs:mob_schema_version` = 1), in-memory runtime registry by entity/instance UUID, and safe identity-verified cleanup that never removes unrelated entities.
- Attribute, display-name and equipment application on live Paper entities; one bounded drop-table roll per death; external removal cleanup without death trigger.
- Runtime boss phases using the existing `BossStateMachine` with one-way `PHASE_1 -> PHASE_2`, Adventure boss bars bounded to 32 nearby players within 48 blocks, and cleanup on death/removal/despawn/disable.
- Optional public-contract integrations: NexusSkills lifecycle triggers `MOB_SPAWN`, `MOB_DEATH`, `MOB_PHASE_TRANSITION` (async invocation, sorted, max 16 per event, variables `mob_id`/`mob_instance_id` plus phase variables); NexusCombat routing for Nexus mob melee hits through one explicit `DamageRequest` (`nexus:mobs`, `PHYSICAL`, `nexus:default`, `PAPER_VANILLA`) with the original event cancelled only when Combat accepts; vanilla behavior remains when services are absent.
- Evidence (after 2027-01-01 review follow-up fixes): `./gradlew clean build --no-daemon --console=plain --max-workers=1` passed on Java 25.0.5.1+2 in 43s with 14 `nexus-api` + 28 `nexus-common` + 47 `nexus-core` + 37 `nexus-skills` + 133 `nexus-combat` + 78 `nexus-mobs` = **337 tests**, 0 failed/errored/skipped (the `--max-workers=1` flag was needed on the local host because default parallel test workers exceeded the host paging-file/native-memory limit). `nexus-mobs-0.1.0-SNAPSHOT.jar` = 426,478 bytes, 313 entries, SHA-256 `8dc50730666031ad7f815201bdf75a23244b85268f073014c6b774ca008c0989`; JAR inspection and offline metadata validation (`VALIDATION_ERRORS=[]`) passed. Paper 26.3-277 staging with NexusCore, NexusSkills, NexusCombat, NexusMobs and a temporary external probe returned `STAGING PROBE COMPLETE failures=0 ok=35`, exit code 0, clean shutdown and no Nexus exceptions. Details, API gaps and limitations are in [NEXUS_MOBS.md](../modules/NEXUS_MOBS.md) and `DEVELOPMENT_LOG.md`; CI result is recorded in the PR handoff.

M2 exit: clean build, all tests pass, separate NexusCombat and NexusMobs JARs load with NexusCore on staging, combat application semantics are verified, a configured mob spawns and cleans up, a boss phase transition works, and optional Skills/Combat integration is verified.

M2 baseline: PR #12 merged into `main` as merge commit `409805894cf52c905d30c5b4735a4706311dd528`; M2.1 NexusCombat is implemented and accepted (PR #10 merge `04460c9`; PR #12 CI run 52247460097 on `3558802` and fresh Paper 26.3 staging 60/60 checks on JAR 413,086 bytes SHA-256 `06a977e4ec73d5c10a025f165f1b74d5ecacc306fb42458ac0a9f6d8b9bb339e`). M2.2-1 and M2.2-2 NexusMobs are implemented on branch `feature/m2-mobs-runtime` and pending independent review/owner acceptance. The M2 contract baseline is in `docs/modules/NEXUS_COMBAT.md` and `docs/modules/NEXUS_MOBS.md`.

## M3 — NexusItems (P2)
Item registry, PDC identity, stats/rarity, Skills abilities, persistence tests.

## M4 — Compatibility/migration (P2)
MythicMobs/MMOItems feature inventories, versioned adapters, migrator, fixtures/matrix and staged coexistence guide.

## M5 — Expansion (P3)
NexusEnchant, RPG, Dungeons, Quest, HUD and Models.

No milestone is complete until acceptance criteria, tests, docs and limitations are recorded. Production rollout requires backup, staging validation and owner approval.
