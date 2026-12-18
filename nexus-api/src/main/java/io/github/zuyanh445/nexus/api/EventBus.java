package io.github.zuyanh445.nexus.api;

import java.util.function.Consumer;

/**
 * Synchronous typed event bus for Nexus events.
 *
 * <p>Publishing delivers the event on the caller's thread. Listeners subscribed
 * to a supertype receive events of its subtypes. Listener exceptions are
 * isolated and reported to NexusCore logging; they do not stop other listeners.
 * There is no ordering priority, cancellation or asynchronous delivery in M0.
 * Implementations are thread-safe. Subscriptions must be closed by their owner
 * during cleanup.</p>
 */
public interface EventBus {

    /**
     * Subscribes to a Nexus event type.
     *
     * @throws NullPointerException if an argument is null
     * @throws IllegalArgumentException if {@code eventType} is not a Nexus event type
     * @throws IllegalStateException if the bus is closed
     */
    <T extends NexusEvent> Subscription subscribe(Class<T> eventType, Consumer<? super T> listener);

    /**
     * Publishes an event synchronously to the current matching listeners.
     *
     * @throws NullPointerException if {@code event} is null
     * @throws IllegalStateException if the bus is closed
     */
    void publish(NexusEvent event);
}
