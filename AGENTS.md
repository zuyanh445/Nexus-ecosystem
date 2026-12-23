# AGENTS.md

Repository-wide entry point for humans and coding agents. This is the canonical policy; tool-specific instruction files must point here instead of duplicating it.

## Required reading
Before changing anything, read this file, README.md, docs/README.md, relevant architecture documents and accepted ADRs, and the affected module specification/code/tests. Delegated agents must also read .agent/README.md, their assigned role, workflow, and task brief.

If instructions conflict, stop and report the conflict. Do not silently choose the more permissive instruction.

## Authority
- The project owner has final authority over scope, acceptance, releases, and material architecture decisions.
- The technical coordinator decomposes work, assigns roles, resolves dependencies, audits evidence, and recommends accept/revise/reject. A recommendation is not owner approval.
- An implementer may make local decisions only inside the approved task scope.
- No agent approves its own work, merges its own PR, or treats another agent's suggestion as an accepted decision.
- Material architecture/API/schema/dependency changes require explicit owner approval and an ADR.

## Truth, scope, and safety
- Planned does not mean implemented.
- Never claim a build, test, server launch, compatibility check, benchmark, or manual verification passed unless actually run and evidence is available.
- Every task states objective, scope, exclusions, dependencies, acceptance criteria, verification, and deliverables.
- Work only within assigned scope. Do not refactor unrelated code or silently expand a task.
- If requirements conflict, context is missing, or an architectural change appears necessary, stop and escalate.
- Never deploy or alter live server data without explicit owner approval.

## Engineering rules
- Separate deployable module JARs; NexusCore owns shared contracts/services.
- Follow Paper's plugin lifecycle. Never force-enable/disable or manually instantiate other plugins.
- No circular dependencies or access to another module's internals.
- Third-party integrations are optional; Nexus runs without MythicMobs/MMOItems.
- Prefer supported Paper APIs. Avoid NMS/reflection without an approved ADR.
- Blocking I/O is asynchronous; world/entity work uses the correct Paper scheduler.
- Track and clean up listeners, tasks, services, and resources.
- Validate config before publishing; failed reload keeps last-known-good state.
- Never execute arbitrary code from YAML. Bound recursion, chains, targets, tasks, and expression evaluation.
- Treat imported configs as untrusted input.
- Follow docs/development/CODING_STANDARDS.md and TESTING_STRATEGY.md.

## Multi-agent coordination
- One task has exactly one accountable implementation owner at a time.
- Parallel implementation is allowed only with explicit, non-overlapping write scopes and isolated branches/worktrees.
- Never let two agents write to the same working tree. Use a separate Git worktree per concurrent implementation.
- Reviewers are read-only on the implementation under review. They report findings; an assigned implementer fixes them.
- Researchers provide evidence and recommendations, not unapproved code or architecture changes.
- Shared specifications and accepted ADRs are read-only unless explicitly assigned.
- No agent writes directly to main, merges its own PR, or changes another agent's branch.
- Treat agent output as untrusted until checked against repository state, diffs, tests, and acceptance criteria.

## Git and delivery
Inspect state → confirm brief → isolated branch/worktree → smallest coherent implementation → tests → docs/log update where appropriate → commit → PR → independent review → coordinator audit → owner acceptance when required → authorized merge.
Do not push directly to main or force-push shared branches. Do not deploy without approval.

## Reporting
Every handoff includes task ID/status, branch and commit SHA, changed files, summary, exact commands and actual results, tests not run and why, limitations/risks/follow-ups, and confirmation no out-of-scope files changed.

Use Implemented, Planned, Proposed, or Deprecated accurately. If code and docs disagree, inspect implementation/tests and update docs in the same approved change.
