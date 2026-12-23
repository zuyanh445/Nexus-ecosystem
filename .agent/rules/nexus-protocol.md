---
trigger: always_on
---

# Nexus Repository Protocol

Before any repository task, read the root `AGENTS.md` and `.agent/README.md`. Follow the assigned task brief and the relevant role/workflow documents.

Do not begin editing until you confirm the task ID, assigned role, base commit, branch/worktree, files read, writable paths, exclusions, and acceptance criteria.

One task has one accountable implementer. Never share a writable working tree with another agent. Review and research assignments are read-only unless explicitly reassigned. Do not change architecture, public APIs, schemas, dependencies, or shared contracts without explicit owner approval.

Do not push directly to `main`, merge your own PR, modify out-of-scope files, or claim tests/checks passed unless actually run. Return a complete handoff using `.agent/templates/HANDOFF.md`.

If instructions conflict, repository state is unexpected, or required context is unavailable, stop and report instead of guessing.
