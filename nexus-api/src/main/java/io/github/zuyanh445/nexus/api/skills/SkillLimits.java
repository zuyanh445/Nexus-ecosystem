package io.github.zuyanh445.nexus.api.skills;

/**
 * Immutable execution limits for a NexusSkills engine.
 *
 * <p>All limits must be positive. Defaults are conservative and are enforced
 * for parsed definitions and for runtime execution, including delayed and
 * chained actions.</p>
 *
 * @param maxChainDepth maximum CHAIN depth below the top-level skill
 * @param maxActionsPerExecution maximum actions executed across one invocation
 * @param maxTargetsPerSelector maximum targets a selector may return and
 *     maximum explicit target UUIDs accepted per invocation
 * @param maxPendingDelayedTasks maximum delayed continuations waiting at once
 * @param maxDelayTicks maximum ticks for a single DELAY action
 */
public record SkillLimits(
        int maxChainDepth,
        int maxActionsPerExecution,
        int maxTargetsPerSelector,
        int maxPendingDelayedTasks,
        long maxDelayTicks) {

    public SkillLimits {
        requirePositive("maxChainDepth", maxChainDepth);
        requirePositive("maxActionsPerExecution", maxActionsPerExecution);
        requirePositive("maxTargetsPerSelector", maxTargetsPerSelector);
        requirePositive("maxPendingDelayedTasks", maxPendingDelayedTasks);
        if (maxDelayTicks < 1) {
            throw new IllegalArgumentException("maxDelayTicks must be at least 1");
        }
    }

    /** Returns the default M1 limits: depth 8, 64 actions, 32 targets, 128 delays, 1200 ticks. */
    public static SkillLimits defaults() {
        return new SkillLimits(8, 64, 32, 128, 1200L);
    }

    private static void requirePositive(String name, int value) {
        if (value < 1) {
            throw new IllegalArgumentException(name + " must be at least 1");
        }
    }
}
