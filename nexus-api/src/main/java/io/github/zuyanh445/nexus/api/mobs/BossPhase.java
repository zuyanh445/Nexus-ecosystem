package io.github.zuyanh445.nexus.api.mobs;

/**
 * Ordered boss phases for the M2.2 two-phase boss MVP.
 *
 * <p>{@link #PHASE_1} is the initial phase and {@link #PHASE_2} is the second
 * phase. Transitions are one-way from {@code PHASE_1} to {@code PHASE_2}.</p>
 */
public enum BossPhase {
    /** Initial boss phase. */
    PHASE_1,
    /** Second boss phase. */
    PHASE_2
}
