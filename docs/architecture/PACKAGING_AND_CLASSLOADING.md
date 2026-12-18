# Packaging and Classloading Contract

**Status: Implemented and staging-verified for M0 NexusCore packaging; cross-plugin module loading Planned.**

## Decision

NexusCore and future Nexus gameplay modules are Paper plugins. They use
`paper-plugin.yml` and Paper's supported plugin dependency classpath joining.

NexusCore is the only deployable JAR in M0:

- `nexus-api`, `nexus-common`, `nexus-paper` and `nexus-core` are compiled as separate Gradle projects.
- The deployable `nexus-core-0.1.0-SNAPSHOT.jar` contains all four projects and the required third-party libraries.
- `nexus-api` is loaded once, by the NexusCore Paper plugin classloader.
- `nexus-api` is Paper-independent and has no Bukkit or Paper types on its compile classpath.
- `nexus-paper` is a library, not a separate plugin.

## Future gameplay modules

A future gameplay module is a separate Paper plugin JAR. It must:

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
version. `NexusApi.API_VERSION` is `0.1.0` for M0. The module must check that the
service is available and must not keep it after NexusCore disables.

## Rejected alternatives

- A separate `NexusAPI` Paper plugin was rejected because it adds another deployable plugin and lifecycle dependency for M0.
- Shading `nexus-api` into each module was rejected because duplicate classes break type identity and can duplicate static state.
- `libraries` entries in `plugin.yml` download third-party libraries. They do not share a Nexus API owned and loaded by NexusCore.
- Copying `nexus-api` classes into `nexus-core` without a declared Paper dependency contract was rejected because modules would not have a supported access mechanism.

## M0 limits

M0 has no gameplay module JARs. NexusCore packaging and the bundled `nexus-api`
copy are implemented and checked by the M0 staging smoke test. Real cross-plugin
classloading is verified only when the first gameplay module exists.

Paper's documentation marks Paper plugins as experimental. The local Paper
26.3 build 277 staging test confirmed that `paper-plugin.yml`, command
registration, startup and clean shutdown work for NexusCore. Cross-plugin
classloading with a real gameplay module remains unverified until that module
exists.
