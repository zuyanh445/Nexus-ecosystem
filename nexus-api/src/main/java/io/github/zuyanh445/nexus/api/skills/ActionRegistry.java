package io.github.zuyanh445.nexus.api.skills;

import java.util.Set;

/**
 * Registry of supported action types.
 *
 * <p>Implementations are thread-safe. Type names match {@code [A-Z][A-Z0-9_]{0,63}}.
 * Built-in types: {@code MESSAGE}, {@code DAMAGE}, {@code HEAL},
 * {@code POTION}, {@code PARTICLE}, {@code SOUND}, {@code TELEPORT},
 * {@code DELAY} and {@code CHAIN}.</p>
 */
public interface ActionRegistry {

    /**
     * Registers an action type.
     *
     * @throws NullPointerException if an argument is null
     * @throws IllegalArgumentException if the type name is invalid
     * @throws IllegalStateException if the type is already registered or the
     *     engine is closed
     */
    void register(String type, ActionFactory factory);

    /** True when an action type with this name is registered. */
    boolean isRegistered(String type);

    /** Immutable snapshot of registered action type names. */
    Set<String> types();
}
