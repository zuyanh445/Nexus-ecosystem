package io.github.zuyanh445.nexus.api.skills;

import java.util.Objects;

/**
 * Immutable result of one skill invocation.
 *
 * @param executionId unique ID for cancellation and correlation
 * @param skillId ID of the requested top-level skill
 * @param status execution outcome
 * @param actionsExecuted number of actions executed, including control actions
 * @param targetsSelected number of targets selected by the top-level selector
 * @param chainDepth maximum CHAIN depth reached; zero for a top-level skill
 * @param message failure, cancellation or skip reason; null on success
 */
public record SkillExecutionResult(
        String executionId,
        String skillId,
        Status status,
        int actionsExecuted,
        int targetsSelected,
        int chainDepth,
        String message) {

    /** Execution outcome. */
    public enum Status {
        /** All actions finished without error. */
        SUCCESS,
        /** Conditions were not met or a cooldown is active; no action ran. */
        SKIPPED,
        /** Validation at runtime, a limit or an action failed. */
        FAILED,
        /** The execution was cancelled or the module disabled. */
        CANCELLED
    }

    public SkillExecutionResult {
        Objects.requireNonNull(executionId, "executionId");
        Objects.requireNonNull(skillId, "skillId");
        Objects.requireNonNull(status, "status");
        if (actionsExecuted < 0 || targetsSelected < 0 || chainDepth < 0) {
            throw new IllegalArgumentException("counts must not be negative");
        }
    }

    /** True when the status is {@link Status#SUCCESS}. */
    public boolean successful() {
        return status == Status.SUCCESS;
    }
}
