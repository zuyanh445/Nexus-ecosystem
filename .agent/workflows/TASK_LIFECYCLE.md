# Task Lifecycle

## 1. Intake and planning

The coordinator creates a task brief using `templates/TASK_BRIEF.md`. Before assignment, the brief must identify:
- unique task ID and desired outcome;
- current repository/base commit and relevant milestone;
- one accountable implementer and optional read-only reviewer/researcher;
- allowed write paths and explicit exclusions;
- prerequisites and dependent tasks;
- acceptance criteria that can be checked;
- required tests/checks and expected deliverables;
- whether owner approval is required before implementation or merge.

If any of these are unknown and materially affect safety or correctness, the task is not Ready.

## 2. Assignment and acknowledgement

The assigned agent must acknowledge:
- task ID and role;
- base branch/commit and assigned branch/worktree;
- files/specifications read;
- allowed write scope and exclusions;
- understanding of acceptance criteria;
- conflicts, missing context, or blockers.

No acknowledgement or unclear scope means no implementation begins.

## 3. Implementation

The implementer follows `roles/IMPLEMENTER.md` and `workflows/GIT_ISOLATION.md`. The task remains In Progress until the implementer supplies a complete handoff.

## 4. Independent review

The reviewer follows `roles/REVIEWER.md`, reviews the committed diff against the brief, and submits `templates/REVIEW_REPORT.md`. Reviewers do not edit the implementation. Findings return to the assigned implementer or a newly assigned remediation owner.

## 5. Technical audit

The coordinator checks:
- task scope and changed-file list;
- diff against accepted specs/ADRs;
- test commands and evidence;
- review findings and their disposition;
- documentation/status accuracy;
- integration and dependency impact.

The coordinator records one disposition: Recommend Accept, Request Changes, Blocked, or Escalate to Owner.

## 6. Owner acceptance and merge

Owner acceptance is required for:
- material architecture/API/schema/dependency changes;
- changes to milestone scope or acceptance criteria;
- production deployment or live server/data changes;
- release readiness and hands-on acceptance testing where specified.

Only the authorized maintainer merges after review and required owner approval. The implementing agent does not merge its own work.

## 7. Closeout

After merge:
- verify the merge commit and target branch;
- update relevant documentation and `DEVELOPMENT_LOG.md` where appropriate;
- close the task with links to PR, commit, tests, and remaining follow-ups;
- remove obsolete worktrees/branches only after confirming no unmerged work remains.

## Status definitions

- **Proposed:** not yet approved for execution.
- **Ready:** brief complete, dependencies satisfied, scope and ownership clear.
- **Assigned:** agent selected; acknowledgement pending or complete.
- **In Progress:** implementation/research underway.
- **Implemented:** deliverables submitted; not yet reviewed.
- **In Review:** independent review underway.
- **Changes Requested:** findings require remediation.
- **Accepted:** coordinator review complete and required owner acceptance obtained.
- **Merged:** change is integrated into the target branch.
- **Blocked:** progress requires an external decision/dependency.
- **Cancelled:** owner/coordinator has stopped the task.
