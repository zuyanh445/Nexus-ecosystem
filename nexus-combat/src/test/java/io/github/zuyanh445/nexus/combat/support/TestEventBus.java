package io.github.zuyanh445.nexus.combat.support;

import io.github.zuyanh445.nexus.api.EventBus;
import io.github.zuyanh445.nexus.api.NexusEvent;
import io.github.zuyanh445.nexus.api.Subscription;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Thread-safe synchronous event bus fake recording published events. */
public final class TestEventBus implements EventBus {

    private final CopyOnWriteArrayList<Entry<?>> entries = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<NexusEvent> published = new CopyOnWriteArrayList<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile boolean failOnPublish;

    @Override
    public <T extends NexusEvent> Subscription subscribe(Class<T> eventType, Consumer<? super T> listener) {
        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(listener, "listener");
        if (!NexusEvent.class.isAssignableFrom(eventType)) {
            throw new IllegalArgumentException("Not a Nexus event type: " + eventType.getName());
        }
        if (closed.get()) {
            throw new IllegalStateException("Event bus is closed");
        }
        Entry<T> entry = new Entry<>(eventType, listener);
        entries.add(entry);
        return () -> {
            entry.active.set(false);
            entries.remove(entry);
        };
    }

    @Override
    public void publish(NexusEvent event) {
        Objects.requireNonNull(event, "event");
        if (failOnPublish) {
            throw new IllegalStateException("Simulated event bus failure");
        }
        if (closed.get()) {
            throw new IllegalStateException("Event bus is closed");
        }
        published.add(event);
        for (Entry<?> entry : entries) {
            entry.deliver(event);
        }
    }

    public List<NexusEvent> published() {
        return List.copyOf(published);
    }

    public <T extends NexusEvent> List<T> published(Class<T> type) {
        return published.stream().filter(type::isInstance).map(type::cast).toList();
    }

    public void clear() {
        published.clear();
    }

    public void failOnPublish(boolean fail) {
        this.failOnPublish = fail;
    }

    public void close() {
        closed.set(true);
        entries.clear();
    }

    private static final class Entry<T extends NexusEvent> {
        private final Class<T> type;
        private final Consumer<? super T> listener;
        private final AtomicBoolean active = new AtomicBoolean(true);

        private Entry(Class<T> type, Consumer<? super T> listener) {
            this.type = type;
            this.listener = listener;
        }

        private void deliver(NexusEvent event) {
            if (!active.get() || !type.isInstance(event)) {
                return;
            }
            try {
                listener.accept(type.cast(event));
            } catch (RuntimeException ignored) {
                // Listener isolation matches the core event bus contract.
            }
        }
    }
}
