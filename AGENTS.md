# AGENTS.md

## Read before coding
Read README.md, docs/README.md, docs/architecture/* relevant to the task, ADR-001 and the relevant module specifications.

## Truth and scope
- This repository starts as a documentation baseline. Planned does not mean implemented.
- Never claim builds, tests, server launches or compatibility checks passed unless actually run.
- Work one scoped task at a time. State objective, acceptance criteria and files in scope.
- Do not silently change approved architecture. Propose an ADR and obtain owner approval.

## Engineering rules
- Separate deployable module JARs; NexusCore owns shared contracts/services.
- Follow Paper's plugin lifecycle. Never force-enable/disable or manually instantiate other plugins.
- No circular dependencies or access to another module's internals.
- Third-party integrations are optional; Nexus runs without MythicMobs/MMOItems.
- Prefer supported Paper APIs. Avoid NMS/reflection without an approved ADR.
- Blocking I/O is asynchronous; world/entity work uses the correct Paper scheduler.
- Track and clean up listeners, tasks, services and resources.
- Validate config before publishing; failed reload keeps last-known-good state.
- Never execute arbitrary code from YAML. Bound recursion, chains, targets, tasks and expression evaluation.
- Treat imported configs as untrusted input.

## Workflow
Inspect code/docs → implement smallest coherent change → add/update tests → run relevant builds/tests → update docs and DEVELOPMENT_LOG.md → report exact commands, results, changed files and limitations.
Use a feature branch and PR. Do not push directly to main. Never deploy to production or alter live server data without explicit owner approval.

## Documentation
Mark claims Implemented, Planned, Proposed or Deprecated. Do not present illustrative APIs/config as stable before implementation and tests.
