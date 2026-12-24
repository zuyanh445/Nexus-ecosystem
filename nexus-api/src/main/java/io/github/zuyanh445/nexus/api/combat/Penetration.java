package io.github.zuyanh445.nexus.api.combat;

/**
 * Immutable penetration values carried by a damage request.
 *
 * <p><strong>Armor penetration</strong> is a flat number of damage points in
 * {@code [0, 1_000_000]} subtracted from the profile's armor before armor
 * mitigation. The effective armor is clamped to
 * {@code [0, profile armor]}: {@code effectiveArmor = max(0, armor - armorPenetration)}.</p>
 *
 * <p><strong>Resistance penetration</strong> is a fraction in {@code [0, 1]}
 * subtracted from the profile's resistance for the request damage type. The
 * effective resistance is clamped to {@code [0, 1]}:
 * {@code effectiveResistance = max(0, resistance - resistancePenetration)}.
 * A value of {@code 1} removes any resistance.</p>
 *
 * <p>Penetration only reduces Nexus profile armor and resistance during
 * {@link DamageMitigationMode#NEXUS_CUSTOM} calculation. It does not reduce
 * registered mitigation-stage modifiers and does not bypass Paper's vanilla
 * armor, potion effects, listeners or invulnerability. {@code TRUE} damage
 * and {@link DamageMitigationMode#BYPASS_CUSTOM_MITIGATION} bypass Nexus
 * mitigation and therefore ignore penetration consistently.</p>
 *
 * @param armorPenetration finite flat armor penetration in {@code [0, 1_000_000]}
 * @param resistancePenetration finite resistance penetration fraction in {@code [0, 1]}
 */
public record Penetration(double armorPenetration, double resistancePenetration) {

    /** Maximum allowed armor penetration. */
    public static final double MAX_ARMOR_PENETRATION = DamageProfile.MAX_ARMOR;
    /** Maximum allowed resistance penetration. */
    public static final double MAX_RESISTANCE_PENETRATION = 1.0;
    /** No penetration. */
    public static final Penetration NONE = new Penetration(0.0, 0.0);

    public Penetration {
        if (!Double.isFinite(armorPenetration)
                || armorPenetration < 0.0
                || armorPenetration > MAX_ARMOR_PENETRATION) {
            throw new IllegalArgumentException(
                    "armor penetration must be finite and between 0 and " + MAX_ARMOR_PENETRATION);
        }
        if (!Double.isFinite(resistancePenetration)
                || resistancePenetration < 0.0
                || resistancePenetration > MAX_RESISTANCE_PENETRATION) {
            throw new IllegalArgumentException(
                    "resistance penetration must be finite and between 0 and "
                            + MAX_RESISTANCE_PENETRATION);
        }
    }

    /** Returns the shared no-penetration value. */
    public static Penetration none() {
        return NONE;
    }

    /** Creates penetration with the given armor and resistance values. */
    public static Penetration of(double armorPenetration, double resistancePenetration) {
        return new Penetration(armorPenetration, resistancePenetration);
    }
}
