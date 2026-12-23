package io.github.zuyanh445.nexus.api.combat;

/**
 * Owner-managed registration handle for a combat extension.
 *
 * <p>Closing removes only this registration. Closing is idempotent and safe
 * from any thread, including after the combat engine has closed.</p>
 */
@FunctionalInterface
public interface CombatRegistration extends AutoCloseable {

    /** Removes this registration. Calling this method more than once has no effect. */
    @Override
    void close();
}
