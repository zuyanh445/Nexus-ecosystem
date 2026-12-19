package io.github.zuyanh445.nexus.skills.engine;

import io.github.zuyanh445.nexus.api.skills.SkillConfigException;
import io.github.zuyanh445.nexus.api.skills.SkillLimits;
import io.github.zuyanh445.nexus.api.skills.TargetSelector;
import io.github.zuyanh445.nexus.api.skills.TargetSelectorFactory;
import io.github.zuyanh445.nexus.api.skills.TargetSelectorRegistry;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Thread-safe target selector registry; internal implementation of {@link TargetSelectorRegistry}. */
public final class SimpleTargetSelectorRegistry implements TargetSelectorRegistry {

    private final Map<String, TargetSelectorFactory> factories = new ConcurrentHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean();

    @Override
    public void register(String type, TargetSelectorFactory factory) {
        RegistrySupport.validateName("target selector type", type);
        Objects.requireNonNull(factory, "factory");
        if (closed.get()) {
            throw new IllegalStateException("Target selector registry is closed");
        }
        if (factories.putIfAbsent(type, factory) != null) {
            throw new IllegalStateException("Target selector type already registered: " + type);
        }
        if (closed.get()) {
            factories.remove(type, factory);
            throw new IllegalStateException("Target selector registry is closed");
        }
    }

    @Override
    public boolean isRegistered(String type) {
        return type != null && factories.containsKey(type);
    }

    @Override
    public Set<String> types() {
        return Set.copyOf(factories.keySet());
    }

    public TargetSelector parse(String type, Map<String, Object> config, SkillLimits limits) {
        TargetSelectorFactory factory = factories.get(type);
        if (factory == null) {
            throw new SkillConfigException("type", "unknown target selector type '" + type + "'");
        }
        return factory.parse(config, limits);
    }

    public void close() {
        if (closed.compareAndSet(false, true)) {
            factories.clear();
        }
    }
}
