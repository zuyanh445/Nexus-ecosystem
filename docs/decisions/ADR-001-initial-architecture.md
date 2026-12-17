# ADR-001: Initial Architecture

- **Status:** Accepted
- **Date:** 2026-12-17
- **Owner:** Project owner

## Context
The server currently uses MythicMobs Free and intends to build a broader RPG stack. Greater customization is desired without risking an abrupt migration of live gameplay.

## Decisions
1. Build an independent ecosystem named Nexus Ecosystem.
2. Use modular packaging: independently deployable JARs with shared NexusCore.
3. Use hybrid storage: YAML/JSON authored definitions, SQLite/MySQL runtime data, Paper PDC metadata.
4. Aim for broad compatibility/migration coverage with MythicMobs, MMOItems, MythicLib and selected plugins.
5. Implement adapters, migrators and public APIs; do not hard-depend on third-party plugins.
6. Prioritize Core, Skills, Combat, Mobs, Items, compatibility, then expansion.
7. Keep the existing stack during staged development; test coexistence on staging.
8. Use docs, tests and Git history as durable project memory.

## Consequences
More initial architecture work; module contracts require discipline; compatibility must be verified per version/feature and cannot promise undocumented behavior. Staged migration requires clear ownership of each gameplay feature.

## Rejected
Immediate all-at-once replacement; one monolithic JAR; hard dependency on MythicMobs/MMOItems; YAML-only runtime persistence.

## Revisit when
Paper lifecycle/target version changes; module boundaries cause unavoidable cycles; public APIs cannot satisfy compatibility requirements; multi-server needs change storage/consistency requirements.
