package io.github.zuyanh445.nexus.api.skills;

import java.util.UUID;

/**
 * Live handle for one selected target entity.
 *
 * <p>State methods read the live entity and must be called on the Paper server
 * thread. The ID is stable and safe to read from any thread. Handles become
 * invalid when the entity is removed; check {@link #isValid()} before use.</p>
 */
public interface SkillTarget {

    /** Entity UUID. */
    UUID id();

    /** Display or entity name for diagnostics. Main thread only. */
    String name();

    /** True when the target is a player. Main thread only. */
    boolean isPlayer();

    /** True while the entity is still present in the world. Main thread only. */
    boolean isValid();

    /** True when the entity is valid and has health above zero. Main thread only. */
    boolean isAlive();

    /** Current health points, or zero for non-damageable entities. Main thread only. */
    double health();

    /** Immutable location snapshot. Main thread only. */
    SkillLocation location();
}
