# Git Isolation and Parallel Work

## Default rule

One active implementation task per working tree. For concurrent implementation tasks, use separate Git worktrees and separate branches. Separate chat sessions alone do not isolate files.

## Recommended local setup

Start from an up-to-date `main` and record its exact commit SHA. Example commands:

```bash
git status --short
git fetch origin
git switch main
git pull --ff-only
git worktree add ../Nexus-ecosystem-NM-012 -b feature/NM-012 origin/main
git worktree add ../Nexus-ecosystem-NM-013 -b feature/NM-013 origin/main
```

Each agent receives only its assigned worktree path and branch. Do not point two agents at the same directory.

When a task depends on another unmerged task, do not independently guess at its future API. Either:
1. serialize the tasks until the prerequisite merges; or
2. explicitly base the dependent branch on the prerequisite branch and record that dependency in the brief/PR.

## Write-scope matrix

Before parallel work, list each task's writable paths. Parallel implementation is permitted only when:
- paths do not overlap;
- neither task changes shared contracts required by the other;
- shared build/configuration/descriptor files have a single owner;
- both tasks have a stable agreed interface;
- the coordinator explicitly approves parallel execution.

Treat these as shared/high-coordination paths by default:
- root build files and Gradle settings/version catalogs;
- module build files and plugin descriptors;
- public API packages and exported service contracts;
- persistence schemas and migrations;
- shared configuration formats;
- architecture documents and ADRs;
- dependency graph and module boundary definitions.

Non-overlapping filenames do not guarantee independent work. Two tasks can still conflict semantically through APIs, behavior, tests, or assumptions.

## Commit and PR rules

- Use a task-specific branch name, e.g. `feature/NM-012-spawn-controller`.
- Commit only files within the assigned scope.
- Push only the assigned branch.
- Open a PR against the agreed base branch.
- Include task ID, scope, changed files, tests/evidence, risks, and dependency PRs.
- Do not force-push shared branches. If history must be rewritten, obtain explicit owner/coordinator approval and coordinate with all consumers.
- Do not merge your own PR.

## Integration

Before merge:
1. update the branch from its target base using the agreed safe method;
2. resolve conflicts only in the task's own branch;
3. rerun required tests after conflict resolution;
4. inspect the final diff for accidental scope expansion;
5. obtain independent review and required owner acceptance.

After merge, dependent tasks rebase/update from the new target and verify tests again.

## Important limitation

Git worktrees isolate working directories; they do not prevent semantic conflicts, shared remote branch mistakes, or agents from ignoring instructions. Task ownership, explicit path scopes, PR review, and coordinator control remain necessary.
