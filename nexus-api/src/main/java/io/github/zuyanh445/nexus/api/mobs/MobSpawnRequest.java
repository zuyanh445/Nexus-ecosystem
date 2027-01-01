package io.github.zuyanh445.nexus.api.mobs;

import java.util.Objects;

/**
 * Immutable, Paper-free request to spawn one NexusMobs runtime instance.
 *
 * <p>The request references a mob definition ID and a world name with finite
 * coordinates and orientation. It contains no Bukkit or Paper objects and is
 * safe to pass between threads. The runtime validates that the referenced
 * definition exists, the world exists, the chunk is loaded, the location is
 * inside the world border and configured runtime caps allow another spawn.</p>
 *
 * @param definitionId namespaced ID of an active mob definition
 * @param world world name
 * @param x finite x coordinate
 * @param y finite y coordinate
 * @param z finite z coordinate
 * @param yaw finite yaw
 * @param pitch finite pitch
 */
public record MobSpawnRequest(
        String definitionId,
        String world,
        double x,
        double y,
        double z,
        float yaw,
        float pitch) {

    /** Maximum accepted world name length in characters. */
    public static final int MAX_WORLD_NAME_LENGTH = 256;

    public MobSpawnRequest {
        MobIdentifiers.requireNamespacedId("definitionId", definitionId);
        Objects.requireNonNull(world, "world");
        if (world.isBlank()) {
            throw new IllegalArgumentException("world must not be blank");
        }
        if (world.length() > MAX_WORLD_NAME_LENGTH) {
            throw new IllegalArgumentException(
                    "world must be at most " + MAX_WORLD_NAME_LENGTH + " characters");
        }
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("coordinates must be finite");
        }
        if (!Float.isFinite(yaw) || !Float.isFinite(pitch)) {
            throw new IllegalArgumentException("yaw and pitch must be finite");
        }
    }

    /** Creates a request with zero yaw and pitch. */
    public MobSpawnRequest(String definitionId, String world, double x, double y, double z) {
        this(definitionId, world, x, y, z, 0.0f, 0.0f);
    }
}
