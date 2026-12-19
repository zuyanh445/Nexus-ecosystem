package io.github.zuyanh445.nexus.api.skills;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Paper-facing operations used by the skill engine and built-in actions.
 *
 * <p>NexusSkills provides the Paper implementation. All methods must be called
 * on the Paper server thread. Implementations throw an unchecked exception
 * when an operation cannot be completed; the engine turns that exception into
 * a {@link SkillExecutionResult.Status#FAILED} result.</p>
 */
public interface SkillEnvironment {

    /** Resolves a loaded entity or online player by UUID. */
    Optional<SkillTarget> findTarget(UUID id);

    /**
     * Finds nearby targets around a location, sorted by distance and capped to
     * {@code limit}.
     *
     * @param center search center
     * @param radius search radius in blocks
     * @param limit maximum returned targets
     * @param playersOnly true to return players only
     * @param excludeId optional UUID to exclude, for example the caster
     */
    List<SkillTarget> nearbyTargets(
            SkillLocation center, double radius, int limit, boolean playersOnly, UUID excludeId);

    /** Sends a plain text message to a player target. */
    void sendMessage(SkillTarget target, String message);

    /** Applies damage to a living target. */
    void damage(SkillTarget target, double amount);

    /** Heals a living target. */
    void heal(SkillTarget target, double amount);

    /** Applies a potion effect, identified by key or effect name. */
    void applyPotionEffect(SkillTarget target, String effect, int durationTicks, int amplifier);

    /** Spawns a particle at a location. */
    void spawnParticle(
            SkillLocation location, String particle, int count,
            double offsetX, double offsetY, double offsetZ, double speed);

    /** Plays a sound at a location. */
    void playSound(SkillLocation location, String sound, float volume, float pitch);

    /** Teleports a target to an absolute location. */
    void teleport(SkillTarget target, SkillLocation destination);
}
