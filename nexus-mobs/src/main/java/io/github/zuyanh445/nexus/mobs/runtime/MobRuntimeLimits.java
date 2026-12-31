package io.github.zuyanh445.nexus.mobs.runtime;

/**
 * Bounded runtime limits for NexusMobs spawning and tracking.
 *
 * @param maxActiveMobs maximum active runtime records across all definitions
 * @param maxActivePerDefinition maximum active runtime records per definition
 * @param maxActivePerWorld maximum active runtime records per world name
 * @param maxPendingOperations maximum pending spawn/despawn operations
 */
public record MobRuntimeLimits(
        int maxActiveMobs,
        int maxActivePerDefinition,
        int maxActivePerWorld,
        int maxPendingOperations) {

    public MobRuntimeLimits {
        requirePositive("maxActiveMobs", maxActiveMobs);
        requirePositive("maxActivePerDefinition", maxActivePerDefinition);
        requirePositive("maxActivePerWorld", maxActivePerWorld);
        requirePositive("maxPendingOperations", maxPendingOperations);
    }

    /** Returns conservative defaults: 256 active, 64 per definition, 128 per world, 32 pending. */
    public static MobRuntimeLimits defaults() {
        return new MobRuntimeLimits(256, 64, 128, 32);
    }

    private static void requirePositive(String name, int value) {
        if (value < 1) {
            throw new IllegalArgumentException(name + " must be at least 1");
        }
    }
}
