# Testing Strategy

**Status: Active; M0 and M1 unit tests and local Paper staging checks implemented.**

Layers: unit tests for pure logic/parsing/validation; module integration tests for contracts/events; Paper staging smoke tests; migration regression fixtures; performance tests for high-frequency workloads.

Required cases: invalid/missing config; missing required/optional dependencies; module enable failure and cleanup; failed reload rollback; database outage/recovery/shutdown; player disconnect; entity death/unload/removal; delayed skill cancellation; high action/target counts; shutdown with pending work.

Every task reports exact commands, passed/failed tests, tests not run, Java/Paper versions for staging and known limitations. Compilation alone is not “all tests pass”.

## M0 checks

- Unit tests: `./gradlew clean build --no-daemon --console=plain` (28 in `nexus-common`, 47 in `nexus-core`; 75 total). Coverage includes queue capacity rejection, drain of a full queue on shutdown, SQLite connection open failure, immediate initialization, close before initialization, shutdown racing initialization, and pending-future completion on worker termination.
- Build and shaded JAR: `./gradlew build --no-daemon --console=plain`.
- Staging smoke test: local disposable Paper 26.3-277 server bound to `127.0.0.1:25599`; verify startup, `nexus status`, clean stop, config file and SQLite database creation.
- Not covered in M0: real player command execution, cross-plugin classloading with a gameplay module, MySQL, and production deployment.

## M1 checks

- Unit tests: `./gradlew clean build --no-daemon --console=plain` (28 in `nexus-common`, 47 in `nexus-core`, 34 in `nexus-skills`; 109 total, 0 failed/errored/skipped) on Java 25.0.5.1+2.
- `nexus-skills` coverage: valid and invalid definitions; strict YAML parsing and validation; unknown action/condition/trigger/target rejection; field/type/range errors with file, skill ID and field; action execution and failure handling; condition evaluation including deterministic `CHANCE` and health conditions; selector behavior; chain depth, recursion, action-count and target-count limits; delayed execution cancellation; shutdown cleanup; failed reload preserving last-known-good definitions; cooldown behavior; concurrent invocation.
- Packaging checks: separate 410K `nexus-skills-0.1.0-SNAPSHOT.jar` (311 entries, 257 classes), relocated SnakeYAML Engine, third-party notices, expanded `paper-plugin.yml` and `nexus-module.yml`, no `nexus-api`/Paper/Bukkit/SLF4J classes and no unrelocated SnakeYAML classes. Metadata parsing/dependency validation of the NexusSkills descriptor was run offline with a temporary Java program.
- Staging check: local disposable Paper 26.3-277 (`26.3.build.277-stable`) on Java 25.0.5.1+2 bound to `127.0.0.1:25599`, with NexusCore, NexusSkills and a temporary external probe plugin. Verified cross-plugin API classloading, 6 loaded skills, `SOUND` + `DELAY` + `PARTICLE` success, real entity `DAMAGE` + `POTION` + `TELEPORT` success on a Zombie (health 20 -> 18, speed effect, moved 2.915 blocks), invalid reload failure preserving the 6 skills, recovery reload success, and clean shutdown with no Nexus errors. Details are in [NEXUS_SKILLS.md](../modules/NEXUS_SKILLS.md).
- Not covered in M1: real player connection/in-game `MESSAGE` delivery, event-driven triggers, MySQL, MythicMobs/MMOItems compatibility, and production deployment.
