package io.github.zuyanh445.nexus.api.combat;

/**
 * Immutable critical-strike configuration for a damage request or profile.
 *
 * <p>Critical strikes are opt-in. {@link #DISABLED} is the default, so
 * calculations without an explicit critical configuration keep their
 * pre-critical behavior. A profile may configure a critical strike; a
 * request's non-null critical configuration overrides the profile
 * configuration for that request.</p>
 *
 * <p><strong>Chance:</strong> a finite fraction in {@code [0, 1]}. When
 * critical is enabled, the engine obtains a deterministic roll in
 * {@code [0, 1)} from the immutable request and triggers a critical strike
 * when {@code roll < chance}. A chance of {@code 0} never triggers. A chance
 * of {@code 1} always triggers because the roll is strictly less than one.</p>
 *
 * <p><strong>Multiplier:</strong> a finite multiplier in {@code [1, 10]}
 * applied once after the multiplicative modifier stage:
 * {@code afterCritical = clamp(afterMultiplicative * multiplier)}. A
 * multiplier of {@code 1} is valid and leaves the amount unchanged while the
 * trace still records a triggered critical strike. Critical calculation runs
 * before target mitigation, penetration and caps, and it applies to every
 * damage type including {@code TRUE} because it is not mitigation.</p>
 *
 * @param enabled whether critical calculation is explicitly enabled
 * @param chance finite probability fraction in {@code [0, 1]}
 * @param multiplier finite factor in {@code [1, 10]}
 */
public record CriticalStrike(boolean enabled, double chance, double multiplier) {

    /** Minimum allowed critical chance. */
    public static final double MIN_CHANCE = 0.0;
    /** Maximum allowed critical chance. */
    public static final double MAX_CHANCE = 1.0;
    /** Minimum allowed critical multiplier. */
    public static final double MIN_MULTIPLIER = 1.0;
    /** Maximum allowed critical multiplier. */
    public static final double MAX_MULTIPLIER = 10.0;

    /** Explicitly disabled critical configuration with no chance and identity multiplier. */
    public static final CriticalStrike DISABLED = new CriticalStrike(false, 0.0, 1.0);

    public CriticalStrike {
        if (!Double.isFinite(chance) || chance < MIN_CHANCE || chance > MAX_CHANCE) {
            throw new IllegalArgumentException(
                    "critical chance must be finite and between " + MIN_CHANCE + " and " + MAX_CHANCE);
        }
        if (!Double.isFinite(multiplier)
                || multiplier < MIN_MULTIPLIER
                || multiplier > MAX_MULTIPLIER) {
            throw new IllegalArgumentException(
                    "critical multiplier must be finite and between "
                            + MIN_MULTIPLIER + " and " + MAX_MULTIPLIER);
        }
    }

    /** Returns the shared disabled configuration. */
    public static CriticalStrike disabled() {
        return DISABLED;
    }

    /** Creates an explicitly enabled critical configuration. */
    public static CriticalStrike enabled(double chance, double multiplier) {
        return new CriticalStrike(true, chance, multiplier);
    }
}
