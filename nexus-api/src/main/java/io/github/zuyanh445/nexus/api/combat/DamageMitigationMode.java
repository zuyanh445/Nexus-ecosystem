package io.github.zuyanh445.nexus.api.combat;

/** Selects which layer owns armor and resistance mitigation. */
public enum DamageMitigationMode {
    /** Let Paper and the server's normal damage pipeline apply vanilla mitigation. */
    PAPER_VANILLA,
    /** Skip Nexus custom mitigation; Paper cancellation, invulnerability and protections still apply. */
    BYPASS_CUSTOM_MITIGATION,
    /** Calculate Nexus profile mitigation. Application is rejected until a no-double-mitigation strategy is verified. */
    NEXUS_CUSTOM
}
