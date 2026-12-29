package io.github.zuyanh445.nexus.api.mobs;

/**
 * Immutable snapshot used to evaluate a boss phase transition.
 *
 * <p>The snapshot contains no Paper objects. {@code healthRatio} is the
 * current health divided by maximum health and must be finite in
 * {@code [0, 1]}. {@code currentTick} is a non-negative server tick value.
 * {@code active} reports whether the boss is active and {@code removed}
 * reports whether the boss entity has been removed.</p>
 *
 * @param healthRatio current health ratio in {@code [0, 1]}
 * @param currentTick non-negative server tick
 * @param active true when the boss is active
 * @param removed true when the boss has been removed
 */
public record BossStateSnapshot(double healthRatio, long currentTick, boolean active, boolean removed) {

    public BossStateSnapshot {
        if (!Double.isFinite(healthRatio) || healthRatio < 0.0 || healthRatio > 1.0) {
            throw new IllegalArgumentException("healthRatio must be finite and between 0 and 1");
        }
        if (currentTick < 0) {
            throw new IllegalArgumentException("currentTick must not be negative");
        }
    }
}
