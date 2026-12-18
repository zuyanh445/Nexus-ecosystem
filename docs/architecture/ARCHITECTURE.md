# Architecture

**Status: Approved target design; M0 foundation implemented.**

## Layers
1. nexus-api: public interfaces and shared domain contracts.
2. nexus-common: shared utilities/value types where Paper-independent.
3. nexus-paper: Paper-specific adapters.
4. nexus-core: plugin entry point, module coordination, registries, config, storage abstractions, events and diagnostics.
5. Gameplay modules: mobs, skills, combat, items and later RPG features.
6. Integration adapters: optional third-party connections.

Each deployable module is a separate JAR and follows Paper's normal plugin lifecycle. NexusCore is a required dependency for Nexus gameplay modules. Do not build a custom loader that bypasses Paper or force-enables/disables plugins.

M0 implements only the four foundation Gradle projects. `nexus-core` is the only deployable plugin JAR; `nexus-paper` is a library. The exact Paper plugin dependency and classloading contract is in [PACKAGING_AND_CLASSLOADING.md](PACKAGING_AND_CLASSLOADING.md). Gameplay modules are planned for later milestones.

Modules declare stable IDs, versions, compatible Nexus API ranges and required/optional dependencies. Use public service interfaces and typed events. Avoid circular dependencies and private implementation access.

Database/blocking file I/O runs asynchronously. World/entity operations use the correct Paper server/entity scheduler for the chosen Paper version. Pass immutable snapshots across threads where practical.

Reload parses and validates candidate configuration first, then publishes it. On failure retain last-known-good state. Config reload is not plugin reload; report restart-required changes.

Skill execution is declarative and bounded. Never evaluate arbitrary code from YAML. Limit recursion, chain depth, action/target counts, delayed tasks and execution time.

Use semantic versioning. Breaking changes may occur during 0.x but must be documented. Stable 1.x public API breaks require a major version and migration guide.
