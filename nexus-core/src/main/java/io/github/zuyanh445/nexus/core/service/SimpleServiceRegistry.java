package io.github.zuyanh445.nexus.core.service;

import io.github.zuyanh445.nexus.api.ServiceKey;
import io.github.zuyanh445.nexus.api.ServiceRegistration;
import io.github.zuyanh445.nexus.api.ServiceRegistry;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Thread-safe typed service registry with duplicate rejection and closeable registrations. */
public final class SimpleServiceRegistry implements ServiceRegistry, AutoCloseable {

    private final ConcurrentHashMap<String, Entry<?>> entries = new ConcurrentHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean();

    @Override
    public <T> ServiceRegistration register(ServiceKey<T> key, T service) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(service, "service");
        if (closed.get()) {
            throw new IllegalStateException("Service registry is closed");
        }
        Entry<T> entry = new Entry<>(key, service);
        if (entries.putIfAbsent(key.id(), entry) != null) {
            throw new IllegalStateException("Service already registered: " + key.id());
        }
        if (closed.get()) {
            entries.remove(key.id(), entry);
            throw new IllegalStateException("Service registry is closed");
        }
        AtomicBoolean active = new AtomicBoolean(true);
        return () -> {
            if (active.compareAndSet(true, false)) {
                entries.remove(key.id(), entry);
            }
        };
    }

    @Override
    public <T> Optional<T> find(ServiceKey<T> key) {
        Objects.requireNonNull(key, "key");
        Entry<?> entry = entries.get(key.id());
        if (entry == null || !entry.key.type().equals(key.type())) {
            return Optional.empty();
        }
        return Optional.of(key.type().cast(entry.service));
    }

    @Override
    public <T> T require(ServiceKey<T> key) {
        Objects.requireNonNull(key, "key");
        return find(key).orElseThrow(() -> new NoSuchElementException("Service not registered: " + key.id()));
    }

    /** Rejects future registrations and clears all current entries. */
    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            entries.clear();
        }
    }

    private static final class Entry<T> {
        private final ServiceKey<T> key;
        private final T service;

        private Entry(ServiceKey<T> key, T service) {
            this.key = key;
            this.service = service;
        }
    }
}
