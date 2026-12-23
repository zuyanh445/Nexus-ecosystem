# Conflict Resolution

## When to stop

Stop editing and notify the coordinator when:
- another agent is editing or has changed a file in your assigned write scope;
- the task requires an unassigned file or shared contract;
- repository state differs materially from the brief's base commit;
- an accepted ADR conflicts with the requested implementation;
- a dependency task has changed its interface;
- instructions from the owner, coordinator, repository, or tool disagree;
- a merge/rebase conflict suggests different architectural assumptions rather than a mechanical overlap.

Do not overwrite, reset, stash, cherry-pick, or clean another agent's work without explicit coordination.

## Classify the conflict

1. **Working-tree conflict:** two sessions share a checkout. Stop one writer; move to separate worktrees.
2. **File conflict:** branches modify the same file. Assign one owner or serialize the edits; integrate one change before the next.
3. **Interface conflict:** tasks assume different APIs/contracts. Pause dependent work and agree the interface first.
4. **Architecture conflict:** proposed behavior differs from an accepted ADR or module boundary. Prepare options and escalate to owner; do not implement a unilateral compromise.
5. **Requirement conflict:** task brief and specification disagree. Coordinator clarifies source of truth and updates the brief before work resumes.
6. **Tool/context conflict:** an agent cannot access required files or tools. Provide the exact missing context or reassign; never let it fabricate repository state.

## Resolution record

For every material conflict, record:
- affected task IDs, branches, files, and commits;
- conflict category and concrete evidence;
- options considered and trade-offs;
- chosen resolution and decision owner;
- tasks/branches that must be updated;
- tests/reviews required after resolution.

Resume only after ownership and write scope are unambiguous.
