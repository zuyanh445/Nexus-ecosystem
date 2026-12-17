# AGENTS.md — Repository rules

## Read first
Read README.md, docs/README.md, docs/architecture/SYSTEM_OVERVIEW.md, docs/architecture/ARCHITECTURE.md, ADR-001 and every specification relevant to the task before editing.

## Truth and scope
- This repository begins as an architecture/documentation baseline. Planned does not mean implemented.
- Never claim a feature, build, test, server launch or compatibility result unless verified.
- Work on one scoped task at a time. State objective, acceptance criteria and files in scope.
- Do not silently change approved architecture. Propose an ADR/change for owner approval.

## Engineering rules
- Separate JARs for independently deployable modules; NexusCore provides shared contracts/services.
- Follow Paper plugin lifecycle. Never force-load or manually enable/disable other plugins.
- Avoid circular dependencies and access to another module's internals.
- Integrations are optional adapters. Nexus must run without MythicMobs/MMOItems.
- Use public Paper APIs; avoid NMS/reflection unless justified by an approved ADR.
- Do blocking I/O asynchronously; world/entity work on the correct Paper scheduler.
- Track and clean up listeners, tasks, services and resources.
- Validate config before publishing it. Failed reload keeps last-known-good state.
- Never execute arbitrary code from YAML. Bound recursion, chains, targets, tasks and expression evaluation.
- Treat imported files as untrusted input.

## Workflow
1. Inspect current code and docs.
2. Implement the smallest coherent change.
3. Add/update tests.
4. Run relevant tests and builds; report exact commands and results.
5. Update docs and DEVELOPMENT_LOG.md.
6. Report changed files, limitations and untested cases.
7. Use a feature branch and PR. Do not push directly to main.
8. Never deploy to the production server or modify live server data without explicit owner approval.

## Documentation status
Mark statements Implemented, Planned, Proposed or Deprecated where needed. Do not present illustrative config/API examples as stable until implemented and tested.
