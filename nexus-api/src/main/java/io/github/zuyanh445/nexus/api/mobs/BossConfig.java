package io.github.zuyanh445.nexus.api.mobs;

/**
 * Immutable two-phase boss configuration.
 *
 * <p>{@code transitionThreshold} is the health ratio at or below which the
 * boss moves from phase 1 to phase 2. It must be finite and strictly between
 * {@code 0} and {@code 1}. {@code transitionCooldownTicks} is the minimum
 * number of ticks required between transitions and must be non-negative and at
 * most {@link #MAX_COOLDOWN_TICKS}.</p>
 *
 * <p>In the two-phase MVP at most one transition can occur, so the cooldown
 * gate cannot block the first transition. The value is still validated and
 * recorded for a future multi-phase extension.</p>
 *
 * @param transitionThreshold health ratio threshold in {@code (0, 1)}
 * @param transitionCooldownTicks non-negative cooldown in ticks
 */
public record BossConfig(double transitionThreshold, int transitionCooldownTicks) {

    /** Maximum accepted transition cooldown in ticks. */
    public static final int MAX_COOLDOWN_TICKS = 1_200_000;

    public BossConfig {
        if (!Double.isFinite(transitionThreshold)
                || transitionThreshold <= 0.0
                || transitionThreshold >= 1.0) {
            throw new IllegalArgumentException(
                    "transitionThreshold must be finite and strictly between 0 and 1");
        }
        if (transitionCooldownTicks < 0 || transitionCooldownTicks > MAX_COOLDOWN_TICKS) {
            throw new IllegalArgumentException(
                    "transitionCooldownTicks must be between 0 and " + MAX_COOLDOWN_TICKS);
        }
    }
}
