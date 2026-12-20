package io.github.zuyanh445.nexus.api.combat;

/**
 * Selects which layer owns target armor and resistance mitigation.
 *
 * <p>Nexus never changes vanilla mitigation flags on the Paper damage call.
 * In all modes Paper's normal damage path still applies its own armor, potion
 * effects, invulnerability checks and listener cancellation. TRUE damage
 * bypasses only Nexus custom mitigation; it never bypasses Paper cancellation,
 * target availability checks, protection listeners or server safety rules.</p>
 */
public enum DamageMitigationMode {

    /**
     * Nexus applies registered additive, multiplicative and mitigation
     * modifiers, but does not apply profile armor or resistance. The resulting
     * amount is passed through Paper's normal damage path, where vanilla
     * armor, potion effects and other plugins may still change the result.
     */
    PAPER_VANILLA,

    /**
     * Skips all Nexus custom mitigation: profile armor, profile resistance and
     * registered mitigation-stage modifiers are not applied. Paper's normal
     * damage path is still used, so Paper cancellation, invulnerability,
     * protection listeners and vanilla mitigation are not bypassed.
     */
    BYPASS_CUSTOM_MITIGATION,

    /**
     * Applies Nexus profile armor and resistance plus registered
     * mitigation-stage modifiers during pure calculation.
     *
     * <p>This mode is calculation-only in M2.1. {@link CombatApi#apply}
     * rejects it with {@link DamageResult.Status#INVALID} because no Paper
     * application strategy has been verified to avoid duplicate vanilla
     * mitigation.</p>
     */
    NEXUS_CUSTOM;

    /** True when requests in this mode can be applied through Paper. */
    public boolean applicationSupported() {
        return this != NEXUS_CUSTOM;
    }
}
