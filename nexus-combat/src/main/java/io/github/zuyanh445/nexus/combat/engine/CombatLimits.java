package io.github.zuyanh445.nexus.combat.engine;

/**
 * Bounded resource limits for a combat engine instance.
 *
 * <p>All limits are explicit and positive so no registration map, profile
 * directory, context map or application queue can grow without bound.</p>
 *
 * @param maxModifiers maximum active modifiers including all scopes
 * @param maxDamageTypes maximum supported damage types including built-ins
 * @param maxProfiles maximum active profiles including the built-in default
 * @param maxPendingApplications maximum accepted Paper applications waiting to complete
 * @param maxProfileFiles maximum {@code .yml} files in the profiles directory
 * @param maxProfileFileBytes maximum bytes read from one profile file
 * @param maxProfileCodePoints maximum YAML code points parsed from one profile file
 * @param maxProfileAliases maximum YAML collection aliases allowed per profile file
 * @param maxQueuedProfileTasks maximum queued profile load or reload tasks
 * @param maxInterceptors maximum active pre-application interceptors
 */
public record CombatLimits(
        int maxModifiers,
        int maxDamageTypes,
        int maxProfiles,
        int maxPendingApplications,
        int maxProfileFiles,
        int maxProfileFileBytes,
        int maxProfileCodePoints,
        int maxProfileAliases,
        int maxQueuedProfileTasks,
        int maxInterceptors) {

    public CombatLimits {
        requirePositive("maxModifiers", maxModifiers);
        requirePositive("maxDamageTypes", maxDamageTypes);
        requirePositive("maxProfiles", maxProfiles);
        requirePositive("maxPendingApplications", maxPendingApplications);
        requirePositive("maxProfileFiles", maxProfileFiles);
        requirePositive("maxProfileFileBytes", maxProfileFileBytes);
        requirePositive("maxProfileCodePoints", maxProfileCodePoints);
        if (maxProfileAliases < 0) {
            throw new IllegalArgumentException("maxProfileAliases must not be negative");
        }
        requirePositive("maxQueuedProfileTasks", maxQueuedProfileTasks);
        requirePositive("maxInterceptors", maxInterceptors);
    }

    /**
     * Creates limits with the pre-interceptor constructor contract: the
     * interceptor limit defaults to {@code 64}.
     */
    public CombatLimits(
            int maxModifiers,
            int maxDamageTypes,
            int maxProfiles,
            int maxPendingApplications,
            int maxProfileFiles,
            int maxProfileFileBytes,
            int maxProfileCodePoints,
            int maxProfileAliases,
            int maxQueuedProfileTasks) {
        this(maxModifiers, maxDamageTypes, maxProfiles, maxPendingApplications,
                maxProfileFiles, maxProfileFileBytes, maxProfileCodePoints,
                maxProfileAliases, maxQueuedProfileTasks, 64);
    }

    /** Returns the M2.1 defaults. */
    public static CombatLimits defaults() {
        return new CombatLimits(256, 64, 64, 128, 64, 64 * 1024, 64 * 1024, 20, 16, 64);
    }

    private static void requirePositive(String name, int value) {
        if (value < 1) {
            throw new IllegalArgumentException(name + " must be at least 1");
        }
    }
}
