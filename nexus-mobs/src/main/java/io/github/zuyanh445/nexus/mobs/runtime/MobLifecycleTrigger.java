package io.github.zuyanh445.nexus.mobs.runtime;

/**
 * Lifecycle trigger names exposed and dispatched through the optional public
 * {@code SkillsApi} contract.
 *
 * <p>Trigger names match the skills trigger grammar
 * {@code [A-Z][A-Z0-9_]{0,63}}. NexusMobs never requires NexusSkills: when the
 * service is absent these triggers are not registered and dispatch is a no-op.</p>
 */
public enum MobLifecycleTrigger {

    /** Dispatched after a spawned mob is registered. */
    MOB_SPAWN,
    /** Dispatched once when a tracked mob dies and its record is claimed. */
    MOB_DEATH,
    /** Dispatched once when a tracked boss changes to its second phase. */
    MOB_PHASE_TRANSITION;

    /** Returns the trigger name registered with NexusSkills. */
    public String triggerName() {
        return name();
    }
}
