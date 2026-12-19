# Packaging and Classloading Contract

**Status: Implemented and staging-verified for M0 NexusCore and M1 NexusSkills packaging and cross-plugin module loading.**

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

## Gameplay modules

A gameplay module (NexusSkills in M1, and future modules) is a separate Paper plugin JAR. It must:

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
removes it during disable. Consumers load it with:

```java
NexusApi api = Bukkit.getServicesManager().load(NexusApi.class);
SkillsApi skills = api.services().require(SkillsApi.SERVICE_KEY);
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
NexusCore descriptor; the NexusSkills `nexus-module.yml` is packaged and was
validated offline with the metadata parser, not dynamically loaded by Core.
