package io.github.zuyanh445.nexus.core.event;

import io.github.zuyanh445.nexus.api.EventBus;
import io.github.zuyanh445.nexus.api.NexusEvent;
import io.github.zuyanh445.nexus.api.Subscription;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Thread-safe synchronous typed event bus.
 *
 * <p>Publishing invokes matching listeners in subscription order on the caller's
 * thread. A listener failure is passed to the error handler and does not stop
 * other listeners. Listener lifetime is controlled by its subscription.</p>
 */
public final class SimpleEventBus implements EventBus, AutoCloseable {

    private final CopyOnWriteArrayList<Entry<?>> entries = new CopyOnWriteArrayList<>();
    private final Consumer<Throwable> errorHandler;
    private final AtomicBoolean closed = new AtomicBoolean();

    public SimpleEventBus(Consumer<Throwable> errorHandler) {
        this.errorHandler = Objects.requireNonNull(errorHandler, "errorHandler");
    }

    @Override
    public <T extends NexusEvent> Subscription subscribe(Class<T> eventType, Consumer<? super T> listener) {
        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(listener, "listener");
        if (!NexusEvent.class.isAssignableFrom(eventType)) {
            throw new IllegalArgumentException("Event type must implement NexusEvent: " + eventType.getName());
        }
        if (closed.get()) {
            throw new IllegalStateException("Event bus is closed");
        }
        Entry<T> entry = new Entry<>(eventType, listener);
        entries.add(entry);
        if (closed.get()) {
            entry.active.set(false);
            entries.remove(entry);
            throw new IllegalStateException("Event bus is closed");
        }
        return () -> {
            if (entry.active.compareAndSet(true, false)) {
                entries.remove(entry);
            }
        };
    }

    @Override
    public void publish(NexusEvent event) {
        Objects.requireNonNull(event, "event");
        if (closed.get()) {
            throw new IllegalStateException("Event bus is closed");
        }
        for (Entry<?> entry : entries) {
            entry.deliver(event, errorHandler);
        }
    }

    /** Rejects future subscriptions and clears all current subscriptions. */
    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            for (Entry<?> entry : entries) {
                entry.active.set(false);
            }
            entries.clear();
        }
    }

    private static final class Entry<T extends NexusEvent> {
        private final Class<T> type;
        private final Consumer<? super T> listener;
        private final AtomicBoolean active = new AtomicBoolean(true);

        private Entry(Class<T> type, Consumer<? super T> listener) {
            this.type = type;
            this.listener = listener;
        }

        private void deliver(NexusEvent event, Consumer<Throwable> errorHandler) {
            if (!active.get() || !type.isInstance(event)) {
                return;
            }
            try {
                listener.accept(type.cast(event));
            } catch (RuntimeException error) {
                try {
                    errorHandler.accept(error);
                } catch (RuntimeException ignored) {
                    // Error reporting must not stop delivery to other listeners.
                }
            }
        }
    }
}
