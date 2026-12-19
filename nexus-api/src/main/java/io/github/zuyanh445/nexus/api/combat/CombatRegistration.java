package io.github.zuyanh445.nexus.api.combat;

/** Owner-managed registration handle for a combat extension. */
@FunctionalInterface
public interface CombatRegistration extends AutoCloseable {
    /** Removes only this registration. Idempotent. */
    @Override
    void close();
}
