# Packaging and Classloading Contract

**Status: Implemented for M0 NexusCore, M1 NexusSkills, M2.1 NexusCombat, M2.2-1 NexusMobs core and M2.2-2 NexusMobs runtime packaging; M0, M1, M2.1, M2.2-1 and M2.2-2 packaging and cross-plugin module loading are staging-verified (M2.2-2 pending review).**

## Decision

NexusCore and future Nexus gameplay modules are Paper plugins. They use
`paper-plugin.yml` and Paper's supported plugin dependency classpath joining.

NexusCore is the only deployable JAR in M0:

- `nexus-api`, `nexus-common`, `nexus-paper` and `nexus-core` are compiled as separate Gradle projects.
- The deployable `nexus-core-0.1.0-SNAPSHOT.jar` contains all four projects and the required third-party libraries.
- `nexus-api` is loaded once, by the NexusCore Paper plugin classloader.
- `nexus-api` is Paper-independent and has no Bukkit or Paper types on its compile classpath.
- `nexus-paper` is a library, not a separate plugin.

In M1, NexusSkills is the first gameplay module JAR:

- `nexus-skills-0.1.0-SNAPSHOT.jar` is a separate deployable Paper plugin. It compiles against `nexus-api` and Paper API as `compileOnly`.
- It bundles its engine, registries, YAML loader, Paper adapters and SnakeYAML Engine 3.2 relocated to `io.github.zuyanh445.nexus.skills.libs.snakeyaml.engine`.
- It contains no `io.github.zuyanh445.nexus.api` classes, no Paper/Bukkit classes and no SLF4J classes.
- Its `paper-plugin.yml` declares the required `NexusCore` server dependency with `load: BEFORE` and `join-classpath: true`; its `nexus-module.yml` declares `id: nexus-skills`, API range `>=0.1.0 <0.2.0` and required `nexus-core`.

In M2.1, NexusCombat is the second gameplay module JAR:

- `nexus-combat-0.1.0-SNAPSHOT.jar` is a separate deployable Paper plugin. It compiles against `nexus-api` and Paper API as `compileOnly` and has no Gradle dependency on `nexus-core`, `nexus-skills` or NexusMobs.
- It bundles its engine, registries, YAML loader, Paper adapter and SnakeYAML Engine 3.2 relocated to `io.github.zuyanh445.nexus.combat.libs.snakeyaml.engine`.
- It contains no `io.github.zuyanh445.nexus.api` classes, no Paper/Bukkit classes, no SLF4J classes and no unrelocated `org/snakeyaml/` classes.
- Its `paper-plugin.yml` declares the required `NexusCore` server dependency with `load: BEFORE` and `join-classpath: true`; its `nexus-module.yml` declares `id: nexus-combat`, API range `>=0.1.0 <0.2.0` and required `nexus-core`.
- It registers `CombatApi` under `nexus:combat` through NexusCore's service registry and unregisters it during disable. It works without MythicMobs/MMOItems and without other gameplay modules.

In M2.2-1/M2.2-2, NexusMobs is the third gameplay module JAR:

- `nexus-mobs-0.1.0-SNAPSHOT.jar` is a separate deployable Paper plugin. It compiles against `nexus-api` and Paper API as `compileOnly` and has no Gradle dependency on `nexus-core`, `nexus-combat`, `nexus-skills` or NexusItems.
- It bundles its Paper-free mob core, runtime coordinator and `PaperMobPlatform` adapter with SnakeYAML Engine 3.2 relocated to `io.github.zuyanh445.nexus.mobs.libs.snakeyaml.engine`.
- It contains no `io.github.zuyanh445.nexus.api` classes, no Paper/Bukkit classes, no SLF4J classes and no unrelocated `org/snakeyaml/` classes.
- Its `paper-plugin.yml` declares the required `NexusCore` server dependency with `load: BEFORE` and `join-classpath: true`, plus optional server dependencies `NexusSkills` (`load: BEFORE`, `required: false`, `join-classpath: false`) and `NexusCombat` (`load: AFTER`, `required: false`, `join-classpath: false`); its `nexus-module.yml` declares `id: nexus-mobs`, API range `>=0.1.0 <0.2.0`, required `nexus-core` and optional `nexus-skills`, `nexus-combat`.
- It registers `MobsApi` under `nexus:mobs` through NexusCore's service registry and unregisters it during disable. It works without MythicMobs/MMOItems and without other gameplay modules; NexusSkills/NexusCombat are resolved at runtime through the NexusCore service registry using their public contracts only (no classpath joining or compile dependency on their JARs). M2.2-2 adds spawning/despawning, PDC identity, runtime registry, boss bars, drop handling and optional service bridges.

## Gameplay modules

A gameplay module (NexusSkills in M1, NexusCombat in M2.1, and future modules) is a separate Paper plugin JAR. It must:

1. Compile against `nexus-api` as `compileOnly`. It must not shade, relocate or copy any `io.github.zuyanh445.nexus.api` class into its JAR.
2. Use `paper-plugin.yml` and declare NexusCore as a required server dependency:

```yaml
dependencies:
  server:
    NexusCore:
      load: BEFORE
      required: true
      join-classpath: true
```

3. Use only public types in `io.github.zuyanh445.nexus.api`. It must not use `nexus-core`, `nexus-common` or `nexus-paper` internals.

`load: BEFORE` makes Paper load and enable NexusCore first. `join-classpath: true`
gives the module classloader access to NexusCore's classpath. Paper documents that
this option exposes the dependency's whole classpath. Package and review rules
must therefore prevent modules from using internal packages. A module must not
declare a Gradle dependency on `nexus-core`.

The module's `nexus-module.yml` declares its stable ID, version, Nexus API range
and required or optional module dependencies. Module metadata and dependency
validation do not replace Paper dependency declarations. Paper owns plugin load
order and lifecycle. Nexus never force-enables, force-disables or manually
instantiates another plugin.

## API access at runtime

NexusCore registers one `NexusApi` service with Paper's `ServicesManager` during
`onEnable` and removes it during `onDisable`. A module with the dependency above
loads the API with:

```java
NexusApi api = Bukkit.getServicesManager().load(NexusApi.class);
```

`NexusApi` exposes the core service registry, event bus, API version and core
version. `NexusApi.API_VERSION` is `0.1.0` for M0/M1. The module must check that the
service is available and must not keep it after NexusCore disables.

NexusSkills registers its public `SkillsApi` implementation in the NexusCore
service registry under `SkillsApi.SERVICE_KEY` (`nexus:skills`) during enable and
removes it during disable. NexusCombat does the same for `CombatApi.SERVICE_KEY`
(`nexus:combat`). Consumers load them with:

```java
NexusApi api = Bukkit.getServicesManager().load(NexusApi.class);
SkillsApi skills = api.services().require(SkillsApi.SERVICE_KEY);
CombatApi combat = api.services().require(CombatApi.SERVICE_KEY);
```

## Rejected alternatives

- A separate `NexusAPI` Paper plugin was rejected because it adds another deployable plugin and lifecycle dependency for M0.
- Shading `nexus-api` into each module was rejected because duplicate classes break type identity and can duplicate static state.
- `libraries` entries in `plugin.yml` download third-party libraries. They do not share a Nexus API owned and loaded by NexusCore.
- Copying `nexus-api` classes into `nexus-core` without a declared Paper dependency contract was rejected because modules would not have a supported access mechanism.

## M0/M1 verification

NexusCore packaging and the bundled `nexus-api` copy were checked by the M0
staging smoke test. M1 verified real cross-plugin classloading on a disposable
local Paper 26.3 build 277 staging server: NexusCore and NexusSkills loaded
together, an external probe plugin confirmed `NexusApi` came from
`plugins/NexusCore.jar` and `SkillsApi` came from `plugins/NexusSkills.jar`, and
`SkillsApi.SERVICE_KEY` resolved through the NexusCore service registry.
NexusSkills loaded 6 definitions and executed real Paper actions; see
[NEXUS_SKILLS.md](../modules/NEXUS_SKILLS.md) for results.

Paper's documentation marks Paper plugins as experimental. The local Paper
26.3 build 277 staging test confirmed that `paper-plugin.yml`, command
registration, startup and clean shutdown work for NexusCore, and that
NexusSkills loads, executes skills and disables cleanly with NexusCore.
NexusCore's runtime module metadata loader still validates only the bundled
NexusCore descriptor; the NexusSkills and NexusCombat `nexus-module.yml` files are
packaged and were validated offline with the metadata parser, not dynamically
loaded by Core.

M2.1 verified NexusCombat on the same disposable local Paper 26.3 build 277
staging setup with NexusCore and a temporary external probe plugin: the probe
resolved `NexusApi` and `CombatApi` (API class origin `nexus-core-0.1.0-SNAPSHOT.jar`
via `join-classpath`), resolved `nexus:combat`, applied real damage, observed
listener modification/cancellation, failed and recovered profile reloads, and
confirmed the service was removed after NexusCombat disabled. NexusCombat loaded
with no Paper/Bukkit API bundled in its JAR; see
[NEXUS_COMBAT.md](../modules/NEXUS_COMBAT.md) for results.

M2.2-1 packaging verification (historical, 2026-12-29): `nexus-mobs-0.1.0-SNAPSHOT.jar` (373,512 bytes, 291 entries, 236 classes, SHA-256 `e67cd4df1b71a3cd86c3ea577bb08dd729d091b05d0ae77b2e4192f2e8eb92f4`) contained 0 `io/github/zuyanh445/nexus/api/` classes (the separate `nexus-api` JAR contained 15 mobs API classes), 255 entries under relocated `io/github/zuyanh445/nexus/mobs/libs/snakeyaml/`, 0 unrelocated SnakeYAML entries, 0 Paper/Bukkit/SLF4J classes and 4 `META-INF/third-party/` entries; expanded metadata validated offline with `VALIDATION_ERRORS=[]`. M2.2-1 had no runtime behavior and no Paper staging launch.

M2.2-2 packaging and runtime verification (2026-12-31, updated 2027-01-01 after review follow-up fixes; branch `feature/m2-mobs-runtime`, pending review): `nexus-mobs-0.1.0-SNAPSHOT.jar` is 426,478 bytes, 313 entries, SHA-256 `8dc50730666031ad7f815201bdf75a23244b85268f073014c6b774ca008c0989`; it has 32 non-relocated module classes, 255 relocated SnakeYAML entries, 4 third-party notices, 0 `io/github/zuyanh445/nexus/api/` classes, 0 unrelocated SnakeYAML entries and 0 Paper/Bukkit/SLF4J classes; `nexus-api` and `nexus-core` JARs each contain 21 mobs API classes. Expanded metadata validates offline with `VALIDATION_ERRORS=[]`. On disposable Paper 26.3-277 staging with NexusCore, NexusSkills, NexusCombat, NexusMobs and a temporary external probe (not committed), optional dependencies loaded in order NexusCore -> NexusSkills -> NexusMobs -> NexusCombat -> probe; the probe resolved `MobsApi`, `SkillsApi` and `CombatApi` through the NexusCore service registry and ran 35 checks with `STAGING PROBE COMPLETE failures=0 ok=35`, exit code 0, clean disable of all four plugins and no Nexus exceptions. See [NEXUS_MOBS.md](../modules/NEXUS_MOBS.md) for exact staging evidence.
