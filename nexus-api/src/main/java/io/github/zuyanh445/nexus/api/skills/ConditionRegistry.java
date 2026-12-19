package io.github.zuyanh445.nexus.api.skills;

import java.util.Set;

/**
 * Registry of supported condition types.
 *
 * <p>Implementations are thread-safe. Type names match {@code [A-Z][A-Z0-9_]{0,63}}.
 * Built-in types: {@code ALWAYS}, {@code CHANCE}, {@code TARGET_EXISTS},
 * {@code HEALTH_BELOW} and {@code HEALTH_ABOVE}.</p>
 */
public interface ConditionRegistry {

    /**
     * Registers a condition type.
     *
     * @throws NullPointerException if an argument is null
     * @throws IllegalArgumentException if the type name is invalid
     * @throws IllegalStateException if the type is already registered or the
     *     engine is closed
     */
    void register(String type, ConditionFactory factory);

    /** True when a condition type with this name is registered. */
    boolean isRegistered(String type);

    /** Immutable snapshot of registered condition type names. */
    Set<String> types();
}
