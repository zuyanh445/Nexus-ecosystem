# Nexus Agent Operating Protocol (NAOP)

**Status: Active process proposal for owner acceptance.** This document set defines how human developers and coding agents coordinate work in this repository. It does not change plugin runtime architecture or authorize any pending product design.

## Start here

1. Read repository-root `AGENTS.md`.
2. Read the assigned task brief from `templates/TASK_BRIEF.md`.
3. Read only the role and workflow documents relevant to the assignment.
4. Read the exact module specifications, accepted ADRs, and implementation areas named by the brief.
5. Confirm the task ID, role, branch, writable paths, exclusions, and acceptance criteria before editing.

## Roles

- **Project owner:** owns priorities, final acceptance, release decisions, and material architecture approval.
- **Technical coordinator:** plans and decomposes tasks, assigns agents, resolves cross-agent dependencies, audits evidence, and recommends disposition. The coordinator cannot override the owner.
- **Implementer:** the single accountable writer for a task; changes only the assigned paths and delivers tests/evidence.
- **Reviewer:** independently inspects a frozen implementation and reports findings. Read-only on implementation files.
- **Researcher:** investigates options and risks, cites evidence, and recommends a decision. Does not implement or change architecture unless separately assigned.

An agent can perform different roles on different tasks, but must have one explicit role per task.

## Non-negotiable coordination rules

1. One task = one accountable implementer.
2. No concurrent writers in the same worktree.
3. Parallel implementation is allowed only with explicit, non-overlapping write scopes and isolated worktrees/branches.
4. Shared contracts, build files, module descriptors, dependency declarations, public APIs, persistence schemas, and architecture docs are high-coordination files. Assign one owner or serialize changes to them.
5. Reviewers do not patch the code they review. They submit findings using the review template.
6. No agent may merge its own work or push directly to `main`.
7. Do not treat model memory, chat history, or an agent's claim as project truth. The repository, accepted ADRs, current code, tests, and owner decisions are authoritative.
8. If two instructions conflict, stop and escalate. Do not guess.
9. If a task requires touching files outside its write scope, stop and request reassignment or explicit scope expansion.
10. Do not run multiple builds that write to the same checkout concurrently.

## Task lifecycle

`Proposed → Ready → Assigned → In Progress → Implemented → In Review → Changes Requested / Accepted → Owner Acceptance (when required) → Merged → Closed`

A task may be blocked or cancelled at any point. “Implemented” means the agent has delivered its work; it does not mean reviewed, accepted, or merged.

See:
- `workflows/TASK_LIFECYCLE.md`
- `workflows/GIT_ISOLATION.md`
- `workflows/CONFLICT_RESOLUTION.md`

## Platform adapters

The shared policy is platform-neutral. Tool-specific files should be thin pointers to `AGENTS.md` and this directory, never independent copies of the rules.

- Codex-compatible tools discover root `AGENTS.md`.
- Claude Code can use a root `CLAUDE.md` that imports `AGENTS.md`; add it only when Claude Code is actually introduced.
- Antigravity workspace rules can point to `AGENTS.md` and this protocol; see `adapters/README.md` before configuring the workspace.
- Freebuff/other agent frontends receive the generic bootstrap and the task brief. Paste or attach the referenced repository files if the frontend does not automatically read workspace files.

Do not assume an agent has read a file merely because it exists. Require the agent to confirm the files it inspected in its task response.

## Templates

- `templates/TASK_BRIEF.md`: assignment contract.
- `templates/REVIEW_REPORT.md`: independent review findings.
- `templates/HANDOFF.md`: implementation/research handoff.

Copy a template per task; do not edit the canonical template to record task-specific data.

## Minimal operating model for the current team

- Primary implementer: DeepSeek through Freebuff, when assigned.
- Secondary agent: Antigravity, initially used for research and independent review; it may implement a separate task only with an explicit write scope.
- Technical coordinator: coordinates task definition, reviews evidence, and manages sequencing.
- Project owner: final acceptance and tester when the milestone requires hands-on validation.

These are initial assignments, not claims that one model is universally better. Reassess based on observed quality, reliability, tool access, and cost.

## What this protocol does not do

This is a human-readable operating protocol, not an automated agent orchestrator. It does not create locks across external agent products, guarantee that an agent obeys instructions, configure branch protection, or run tests. Isolation, task ownership, PR review, and explicit handoffs remain required.
