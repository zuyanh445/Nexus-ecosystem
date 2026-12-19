package io.github.zuyanh445.nexus.api.skills;

import java.util.Set;

/**
 * Registry of supported trigger names.
 *
 * <p>Implementations are thread-safe. Names match {@code [A-Z][A-Z0-9_]{0,63}}.
 * The built-in trigger is {@code MANUAL}. Triggers are labels for invoking
 * skills through {@link SkillsApi#invoke}; event wiring for other triggers is
 * reserved for later modules.</p>
 */
public interface TriggerRegistry {

    /**
     * Registers a trigger name.
     *
     * @throws NullPointerException if {@code name} is null
     * @throws IllegalArgumentException if the name is invalid
     * @throws IllegalStateException if the trigger is already registered or
     *     the engine is closed
     */
    void register(String name);

    /** True when a trigger with this name is registered. */
    boolean isRegistered(String name);

    /** Immutable snapshot of registered trigger names. */
    Set<String> names();
}
