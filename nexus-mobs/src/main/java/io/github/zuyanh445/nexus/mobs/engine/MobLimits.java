package io.github.zuyanh445.nexus.mobs.engine;

/**
 * Bounded resource limits for a NexusMobs engine instance.
 *
 * <p>All limits are explicit so no mob directory, definition catalog or
 * reload queue can grow without bound. Schema bounds (body, drop, boss,
 * attribute, equipment and display-name limits) are constants on the public
 * API records.</p>
 *
 * @param maxMobFiles maximum {@code .yml} files in the mobs directory
 * @param maxDefinitions maximum active mob definitions
 * @param maxMobFileBytes maximum bytes read from one mob file
 * @param maxMobCodePoints maximum YAML code points parsed from one mob file
 * @param maxMobAliases maximum YAML collection aliases allowed per mob file
 * @param maxQueuedReloadTasks maximum queued definition load or reload tasks
 */
public record MobLimits(
        int maxMobFiles,
        int maxDefinitions,
        int maxMobFileBytes,
        int maxMobCodePoints,
        int maxMobAliases,
        int maxQueuedReloadTasks) {

    public MobLimits {
        requirePositive("maxMobFiles", maxMobFiles);
        requirePositive("maxDefinitions", maxDefinitions);
        requirePositive("maxMobFileBytes", maxMobFileBytes);
        requirePositive("maxMobCodePoints", maxMobCodePoints);
        if (maxMobAliases < 0) {
            throw new IllegalArgumentException("maxMobAliases must not be negative");
        }
        requirePositive("maxQueuedReloadTasks", maxQueuedReloadTasks);
    }

    /**
     * Returns the M2.2-1 defaults: 64 files, 64 definitions, 64 KiB file and
     * code-point limits, 20 collection aliases and 16 queued reload tasks.
     */
    public static MobLimits defaults() {
        return new MobLimits(64, 64, 64 * 1024, 64 * 1024, 20, 16);
    }

    private static void requirePositive(String name, int value) {
        if (value < 1) {
            throw new IllegalArgumentException(name + " must be at least 1");
        }
    }
}
