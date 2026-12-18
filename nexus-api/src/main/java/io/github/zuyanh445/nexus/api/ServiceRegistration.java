package io.github.zuyanh445.nexus.api;

/**
 * A service registration owned by the code that registered it.
 *
 * <p>Closing a registration removes only that registration. Closing is
 * idempotent and safe from any thread. Closure does not close the service
 * object itself; the owner of the service must clean up its own resources.</p>
 */
@FunctionalInterface
public interface ServiceRegistration extends AutoCloseable {

    /** Removes this registration. Calling this method more than once has no effect. */
    @Override
    void close();
}
