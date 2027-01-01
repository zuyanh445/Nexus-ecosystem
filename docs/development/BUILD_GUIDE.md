# Build Guide

**Status: Implemented for M0, M1, M2.1, M2.2-1 and M2.2-2.**

## Prerequisites
- Git.
- JDK 25 (the Gradle toolchain requires Java 25).
- The committed Gradle wrapper (`./gradlew` or `gradlew.bat`), pinned to Gradle 9.9.4.
- A disposable Paper staging server for runtime checks. Never use production data.

## Projects
- `nexus-api` — public Paper-free contracts.
- `nexus-common` — Paper-free utilities, version parsing, module metadata and safe YAML support.
- `nexus-paper` — Paper adapter library, not a plugin JAR.
- `nexus-core` — NexusCore Paper plugin (deployable JAR).
- `nexus-skills` — NexusSkills M1 Paper plugin (separate deployable JAR).
- `nexus-combat` — NexusCombat M2.1 Paper plugin (separate deployable JAR).
- `nexus-mobs` — NexusMobs M2.2-1 Paper-free core and M2.2-2 Paper runtime adapter (separate deployable JAR).

## Commands
Run from the repository root:

```bash
./gradlew build
./gradlew test
./gradlew :nexus-common:test
./gradlew :nexus-core:test
./gradlew :nexus-core:shadowJar
./gradlew :nexus-skills:test
./gradlew :nexus-skills:shadowJar
./gradlew :nexus-combat:test
./gradlew :nexus-combat:shadowJar
./gradlew :nexus-mobs:test
./gradlew :nexus-mobs:shadowJar
```

`./gradlew build` runs compilation, tests and the shaded plugin JARs. The deployable
artifacts are:

```text
nexus-core/build/libs/nexus-core-0.1.0-SNAPSHOT.jar
nexus-skills/build/libs/nexus-skills-0.1.0-SNAPSHOT.jar
nexus-combat/build/libs/nexus-combat-0.1.0-SNAPSHOT.jar
nexus-mobs/build/libs/nexus-mobs-0.1.0-SNAPSHOT.jar
```

The NexusCore shaded JAR contains `nexus-api`, `nexus-common`, `nexus-paper`,
`nexus-core`, SQLite JDBC and SnakeYAML Engine. The NexusSkills shaded JAR contains
its engine, registries, YAML loader, Paper adapters and SnakeYAML Engine relocated to
`io.github.zuyanh445.nexus.skills.libs.snakeyaml.engine`. It does not bundle
`nexus-api` (NexusCore supplies it through `join-classpath`), SQLite JDBC, Paper API,
Bukkit classes or SLF4J. Paper API is `compileOnly` and is not bundled in either JAR.
SLF4J API is provided by Paper at runtime and is not bundled. The NexusMobs M2.2-1 shaded JAR contains its Paper-free mob core and plugin scaffold with SnakeYAML Engine relocated to `io.github.zuyanh445.nexus.mobs.libs.snakeyaml.engine`; it does not bundle `nexus-api`, Paper/Bukkit, SLF4J or SQLite JDBC and contains no unrelocated SnakeYAML classes. The NexusCombat shaded JAR contains
its engine, registries, YAML loader and Paper adapter with SnakeYAML Engine relocated to
`io.github.zuyanh445.nexus.combat.libs.snakeyaml.engine`; it does not bundle `nexus-api`,
Paper/Bukkit, SLF4J or SQLite JDBC.

## Pinned versions
- Paper API: `26.3.build.277-stable` (`compileOnly`).
- Paper target: 26.3, build 277.
- Java toolchain: 25.
- Gradle: 9.9.4, Kotlin DSL.
- JUnit: 6.1.3.
- SQLite JDBC: 3.55.0.0.
- SnakeYAML Engine: 3.2.
- Shadow plugin: 9.6.1.

Avoid dynamic dependency versions. Update pinned versions deliberately and rerun
the build, tests and staging smoke test.

## Local staging smoke test
Use a disposable directory outside the repository and never point it at production:

1. Put the Paper 26.3 build 277 server JAR in the temporary directory.
2. Put `nexus-core-0.1.0-SNAPSHOT.jar` and, for M1 checks, `nexus-skills-0.1.0-SNAPSHOT.jar` in its `plugins/` directory.
3. For M1, copy `docs/examples/skills/basic.yml` and `advanced.yml` into `plugins/NexusSkills/skills/` (the plugin loads only files in that directory).
4. Bind to `127.0.0.1` and use a non-default port in `server.properties`.
5. Accept the Minecraft EULA only for this disposable test server.
6. Start with Java 25 and wait for `Done` in the log. Check that NexusCore and NexusSkills enable, that NexusCore validates module metadata, and that NexusSkills logs the loaded skill count or validation errors.
7. Run `/nexus status` from the server console and check the reported versions, module metadata, optional integrations and SQLite storage state.
8. Run `stop` and check that NexusCore and NexusSkills disable cleanly.

M1 staging additionally used a temporary external probe plugin to invoke skills through `SkillsApi`, execute real Paper actions and test failed reload preservation; results are in [NEXUS_SKILLS.md](../modules/NEXUS_SKILLS.md).

For M2.1 staging checks, put `nexus-combat-0.1.0-SNAPSHOT.jar` and
`docs/examples/combat/armored_target.yml` under `plugins/NexusCombat/profiles/`
alongside NexusCore and a temporary external probe plugin. Verify NexusCombat
enables, loads profiles, registers `nexus:combat`, applies real damage with Paper
listeners modifying/cancelling events, reports unavailable targets, preserves
last-known-good profiles on failed reload, removes the service on disable and
stops cleanly; results are in [NEXUS_COMBAT.md](../modules/NEXUS_COMBAT.md).

For M2.2-2 staging checks, put `nexus-core-0.1.0-SNAPSHOT.jar`,
`nexus-skills-0.1.0-SNAPSHOT.jar`, `nexus-combat-0.1.0-SNAPSHOT.jar`,
`nexus-mobs-0.1.0-SNAPSHOT.jar` and the example mobs
`docs/examples/mobs/*.yml` under `plugins/NexusMobs/mobs/`, plus a temporary
external probe plugin (not committed) that uses the public `MobsApi`,
`SkillsApi` and `CombatApi` contracts. Verify definitions load, spawn/despawn and
rejection paths, PDC identity and attribute/equipment/display application, boss
phase transition and skill dispatch, drop handling, external-removal cleanup,
combat-routed mob attack, reload behavior and clean disable; results are in
[NEXUS_MOBS.md](../modules/NEXUS_MOBS.md).

## CI
`.github/workflows/ci.yml` runs `./gradlew build --no-daemon --console=plain` on
Java 25 for pushes and pull requests targeting `main`. The workflow was added in
M0; its first GitHub Actions run must be checked after the branch is pushed.

## Release records
Release candidates record commit SHA, module versions, Java/Paper versions, test
report and known limitations. Do not claim compatibility that was not tested.
