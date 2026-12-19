package io.github.zuyanh445.nexus.api.skills;

import java.util.Objects;

/**
 * Immutable snapshot of a world location.
 *
 * <p>Uses the world name and coordinates only, so it contains no Paper types
 * and can be passed between threads safely.</p>
 */
public record SkillLocation(String world, double x, double y, double z, float yaw, float pitch) {

    public SkillLocation {
        Objects.requireNonNull(world, "world");
        if (world.isBlank()) {
            throw new IllegalArgumentException("world must not be blank");
        }
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("coordinates must be finite");
        }
        if (!Float.isFinite(yaw) || !Float.isFinite(pitch)) {
            throw new IllegalArgumentException("yaw and pitch must be finite");
        }
    }

    /** Returns a copy with the given coordinate offsets applied. */
    public SkillLocation offset(double deltaX, double deltaY, double deltaZ) {
        return new SkillLocation(world, x + deltaX, y + deltaY, z + deltaZ, yaw, pitch);
    }
}
