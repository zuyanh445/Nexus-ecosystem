# Agent Platform Adapters

The repository protocol is canonical in root `AGENTS.md` and `.agent/`. Platform-specific instructions must be short entry points that reference the canonical rules. Never maintain separate full copies.

## Current tools

### Freebuff / DeepSeek

Use the generic bootstrap below as the persistent project instruction if Freebuff supports project-level instructions. If not, include it once at the start of a task and provide the task brief plus referenced files.

```text
You are working in the Nexus-ecosystem repository.
Read AGENTS.md and .agent/README.md before acting.
Follow the assigned task brief and role file exactly.
Confirm task ID, role, base commit, branch/worktree, files read, writable paths, exclusions, and acceptance criteria before editing.
Do not modify files outside the assigned write scope.
Do not share a working tree with another agent.
Do not push to main, merge your own PR, or claim checks passed unless actually run.
Return the completed .agent/templates/HANDOFF.md with exact commits, changed files, commands, results, and limitations.
If repository access or required context is missing, stop and ask for it. Never invent repository state.
```

### Google Antigravity

Configure a workspace rule that points to root `AGENTS.md` and `.agent/README.md`. This repository includes `.agent/rules/nexus-protocol.md` as the concise workspace rule entry point.

For implementation, assign a separate worktree and branch. For review/research, explicitly set the role to Reviewer or Researcher and mark source files read-only. Do not assume Antigravity's workspace isolation automatically isolates Git state; verify the actual directory and branch.

## Future tools

### Codex

Codex reads `AGENTS.md` instructions. Keep root `AGENTS.md` canonical; do not add a second competing policy file.

### Claude Code

When Claude Code is introduced, add a root `CLAUDE.md` containing a short import/reference to `AGENTS.md` (for example, `@AGENTS.md`) and any Claude-specific operational note only. Do not create it just to anticipate a tool that is not in use.

## Generic bootstrap

For any agent frontend without reliable repository instruction discovery, provide:
1. repository URL and exact branch/commit;
2. root `AGENTS.md`;
3. `.agent/README.md`;
4. the assigned role document;
5. the task brief;
6. relevant module specification/ADR;
7. exact writable paths and worktree path.

Require the agent to list files it actually read. A prompt saying “read the repo” is not evidence that the agent has repository access.

## Adapter maintenance

When adding a new coding agent:
- verify its current instruction-file discovery behavior from official documentation or a controlled test;
- add the smallest possible adapter;
- do not duplicate policy;
- test that it reads the shared protocol;
- document limitations and exact setup steps.

The protocol does not itself configure external products or guarantee compliance.
