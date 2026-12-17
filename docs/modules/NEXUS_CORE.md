# NexusCore Specification

**Status: Planned.**

Responsibilities: Paper plugin entry point; core service registry; typed event infrastructure; module metadata/dependency validation; config loading/validation/reload; storage abstraction; shared registries and IDs; scheduler/resource ownership helpers; permissions/commands; integration detection; logging and diagnostics.

Gameplay rules such as boss mechanics, item formulas and quest logic belong in their modules, not Core.

Planned commands: /nexus status, /nexus version, /nexus reload [module|all] (supported config reload only, with validation/rollback), /nexus debug (permission-protected diagnostics).

API requirements: expose interfaces, not mutable internals; document thread-safety/lifecycle validity; prefer constructor injection; version API separately from implementation.

First milestone acceptance: Core starts/stops on pinned Paper target; reports versions; detects optional integrations; validates module metadata/dependencies; cleans up registrations; has unit tests and a staging smoke test.
