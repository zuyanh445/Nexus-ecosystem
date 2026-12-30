package io.github.zuyanh445.nexus.api.mobs;

import java.util.Objects;

/**
 * Immutable result of one boss phase transition evaluation.
 *
 * <p>{@code transitioned} is true only when the boss moved from
 * {@link BossPhase#PHASE_1} to {@link BossPhase#PHASE_2}. In that case
 * {@code previousPhase} is {@code PHASE_1}, {@code currentPhase} is
 * {@code PHASE_2} and {@code totalTransitions} is {@code 1}. When no
 * transition occurs, {@code previousPhase} and {@code currentPhase} are equal
 * and {@code totalTransitions} matches the current phase (0 for phase 1, 1
 * for phase 2). The two-phase MVP never reports more than one total
 * transition.</p>
 *
 * @param transitioned true when a transition occurred during this evaluation
 * @param previousPhase phase before this evaluation
 * @param currentPhase phase after this evaluation
 * @param evaluatedTick tick supplied by the evaluated snapshot
 * @param totalTransitions total transitions since state machine creation (0 or 1)
 * @param reason bounded diagnostic reason
 */
public record BossTransitionResult(
        boolean transitioned,
        BossPhase previousPhase,
        BossPhase currentPhase,
        long evaluatedTick,
        int totalTransitions,
        String reason) {

    /** Maximum accepted length of {@code reason}. */
    public static final int MAX_REASON_LENGTH = 200;

    public BossTransitionResult {
        Objects.requireNonNull(previousPhase, "previousPhase");
        Objects.requireNonNull(currentPhase, "currentPhase");
        Objects.requireNonNull(reason, "reason");
        if (evaluatedTick < 0) {
            throw new IllegalArgumentException("evaluatedTick must not be negative");
        }
        if (totalTransitions < 0 || totalTransitions > 1) {
            throw new IllegalArgumentException("totalTransitions must be 0 or 1");
        }
        if (transitioned) {
            if (previousPhase != BossPhase.PHASE_1 || currentPhase != BossPhase.PHASE_2) {
                throw new IllegalArgumentException(
                        "a transition must move from PHASE_1 to PHASE_2");
            }
            if (totalTransitions != 1) {
                throw new IllegalArgumentException(
                        "a transitioned result must report 1 total transition");
            }
        } else {
            if (previousPhase != currentPhase) {
                throw new IllegalArgumentException(
                        "a non-transitioned result must keep the same phase");
            }
            int expected = currentPhase == BossPhase.PHASE_2 ? 1 : 0;
            if (totalTransitions != expected) {
                throw new IllegalArgumentException(
                        "totalTransitions must be " + expected + " for " + currentPhase);
            }
        }
        if (reason.isBlank() || reason.length() > MAX_REASON_LENGTH) {
            throw new IllegalArgumentException(
                    "reason must be non-blank and at most " + MAX_REASON_LENGTH + " characters");
        }
    }
}
