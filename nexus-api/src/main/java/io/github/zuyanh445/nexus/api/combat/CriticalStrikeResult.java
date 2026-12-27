package io.github.zuyanh445.nexus.api.combat;

import java.util.Objects;

/**
 * Immutable diagnostic outcome of the critical-strike stage.
 *
 * <p>{@code roll} is null when critical is disabled. When critical is enabled
 * the engine records the deterministic roll in {@code [0, 1)} used by the
 * calculation. {@code triggered} is true exactly when critical is enabled and
 * {@code roll < chance}. The effective configuration (chance and multiplier)
 * is preserved even when critical is disabled so a calculation remains
 * self-describing.</p>
 *
 * @param enabled whether critical calculation was enabled for this request
 * @param triggered whether the critical multiplier was applied
 * @param chance effective critical chance in {@code [0, 1]}
 * @param multiplier effective critical multiplier in {@code [1, 10]}
 * @param roll deterministic roll in {@code [0, 1)} when enabled, or null when disabled
 */
public record CriticalStrikeResult(
        boolean enabled,
        boolean triggered,
        double chance,
        double multiplier,
        Double roll) {

    /** Disabled result with no roll and identity multiplier. */
    public static final CriticalStrikeResult DISABLED =
            new CriticalStrikeResult(false, false, 0.0, 1.0, null);

    public CriticalStrikeResult {
        if (!Double.isFinite(chance)
                || chance < CriticalStrike.MIN_CHANCE
                || chance > CriticalStrike.MAX_CHANCE) {
            throw new IllegalArgumentException(
                    "critical chance must be finite and between "
                            + CriticalStrike.MIN_CHANCE + " and " + CriticalStrike.MAX_CHANCE);
        }
        if (!Double.isFinite(multiplier)
                || multiplier < CriticalStrike.MIN_MULTIPLIER
                || multiplier > CriticalStrike.MAX_MULTIPLIER) {
            throw new IllegalArgumentException(
                    "critical multiplier must be finite and between "
                            + CriticalStrike.MIN_MULTIPLIER + " and "
                            + CriticalStrike.MAX_MULTIPLIER);
        }
        if (roll != null && (!Double.isFinite(roll) || roll < 0.0 || roll >= 1.0)) {
            throw new IllegalArgumentException("critical roll must be finite and in [0, 1)");
        }
        if (enabled) {
            Objects.requireNonNull(roll, "roll");
            boolean expected = roll < chance;
            if (triggered != expected) {
                throw new IllegalArgumentException(
                        "triggered must equal roll < chance when critical is enabled");
            }
        } else {
            if (triggered) {
                throw new IllegalArgumentException("disabled critical cannot trigger");
            }
            if (roll != null) {
                throw new IllegalArgumentException("disabled critical must not carry a roll");
            }
        }
    }

    /** Returns the shared disabled result. */
    public static CriticalStrikeResult disabled() {
        return DISABLED;
    }
}
