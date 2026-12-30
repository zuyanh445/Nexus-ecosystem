package io.github.zuyanh445.nexus.mobs.boss;

import io.github.zuyanh445.nexus.api.mobs.BossConfig;
import io.github.zuyanh445.nexus.api.mobs.BossPhase;
import io.github.zuyanh445.nexus.api.mobs.BossStateSnapshot;
import io.github.zuyanh445.nexus.api.mobs.BossTransitionResult;
import java.util.Objects;

/**
 * Deterministic, Paper-free two-phase boss state machine.
 *
 * <p>The machine starts in {@link BossPhase#PHASE_1}. An evaluation transitions
 * to {@link BossPhase#PHASE_2} when the boss is active, not removed and its
 * health ratio is at or below the configured threshold. Evaluation is
 * synchronized and idempotent: repeated evaluations of the same snapshot
 * cannot transition again, a large health change produces at most one
 * transition, transitions are one-way, and the two-phase MVP permits a total
 * of one transition. The cooldown gate runs before a transition; because the
 * MVP permits only one transition, it cannot block that first transition and
 * exists for validated forward compatibility.</p>
 */
public final class BossStateMachine {

    private final BossConfig config;
    private BossPhase phase = BossPhase.PHASE_1;
    private int totalTransitions;
    private boolean hasTransitioned;
    private long lastTransitionTick;

    public BossStateMachine(BossConfig config) {
        this.config = Objects.requireNonNull(config, "config");
    }

    /**
     * Evaluates one immutable snapshot and returns the immutable result.
     *
     * @throws NullPointerException if {@code snapshot} is null
     */
    public synchronized BossTransitionResult evaluate(BossStateSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        long tick = snapshot.currentTick();
        if (phase == BossPhase.PHASE_2) {
            return new BossTransitionResult(
                    false, phase, phase, tick, totalTransitions,
                    "Boss is already in the second phase");
        }
        if (snapshot.removed()) {
            return new BossTransitionResult(
                    false, phase, phase, tick, totalTransitions, "Boss is removed");
        }
        if (!snapshot.active()) {
            return new BossTransitionResult(
                    false, phase, phase, tick, totalTransitions, "Boss is inactive");
        }
        if (snapshot.healthRatio() > config.transitionThreshold()) {
            return new BossTransitionResult(
                    false, phase, phase, tick, totalTransitions,
                    "Health ratio is above the transition threshold");
        }
        if (hasTransitioned && tick - lastTransitionTick < config.transitionCooldownTicks()) {
            return new BossTransitionResult(
                    false, phase, phase, tick, totalTransitions, "Transition cooldown is active");
        }
        BossPhase previous = phase;
        phase = BossPhase.PHASE_2;
        totalTransitions = 1;
        hasTransitioned = true;
        lastTransitionTick = tick;
        return new BossTransitionResult(
                true, previous, phase, tick, totalTransitions,
                "Health ratio is at or below the transition threshold");
    }
}
