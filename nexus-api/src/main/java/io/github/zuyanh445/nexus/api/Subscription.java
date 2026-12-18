package io.github.zuyanh445.nexus.api;

/**
 * A listener subscription owned by the code that subscribed.
 *
 * <p>Closing removes only this subscription. Closing is idempotent and safe
 * from any thread, including from inside a listener callback.</p>
 */
@FunctionalInterface
public interface Subscription extends AutoCloseable {

    /** Removes this subscription. Calling this method more than once has no effect. */
    @Override
    void close();
}
