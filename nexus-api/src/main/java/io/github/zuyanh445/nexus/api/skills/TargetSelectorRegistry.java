package io.github.zuyanh445.nexus.api.skills;

import java.util.Set;

/**
 * Registry of supported target selector types.
 *
 * <p>Implementations are thread-safe. Type names match {@code [A-Z][A-Z0-9_]{0,63}}.
 * Built-in types: {@code SELF}, {@code TARGET}, {@code NEARBY_ENTITIES} and
 * {@code PLAYERS_NEARBY}.</p>
 */
public interface TargetSelectorRegistry {

    /**
     * Registers a target selector type.
     *
     * @throws NullPointerException if an argument is null
     * @throws IllegalArgumentException if the type name is invalid
     * @throws IllegalStateException if the type is already registered or the
     *     engine is closed
     */
    void register(String type, TargetSelectorFactory factory);

    /** True when a target selector type with this name is registered. */
    boolean isRegistered(String type);

    /** Immutable snapshot of registered type names. */
    Set<String> types();
}
