package io.github.zuyanh445.nexus.skills.engine;

import io.github.zuyanh445.nexus.api.skills.TriggerRegistry;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Thread-safe trigger registry; internal implementation of {@link TriggerRegistry}. */
public final class SimpleTriggerRegistry implements TriggerRegistry {

    private final Set<String> names = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean closed = new AtomicBoolean();

    @Override
    public void register(String name) {
        RegistrySupport.validateName("trigger", name);
        if (closed.get()) {
            throw new IllegalStateException("Trigger registry is closed");
        }
        if (!names.add(name)) {
            throw new IllegalStateException("Trigger already registered: " + name);
        }
        if (closed.get()) {
            names.remove(name);
            throw new IllegalStateException("Trigger registry is closed");
        }
    }

    @Override
    public boolean isRegistered(String name) {
        return name != null && names.contains(name);
    }

    @Override
    public Set<String> names() {
        return Set.copyOf(names);
    }

    public void close() {
        if (closed.compareAndSet(false, true)) {
            names.clear();
        }
    }

    static String requireValidName(String label, String name) {
        Objects.requireNonNull(name, label);
        RegistrySupport.validateName(label, name);
        return name;
    }
}
