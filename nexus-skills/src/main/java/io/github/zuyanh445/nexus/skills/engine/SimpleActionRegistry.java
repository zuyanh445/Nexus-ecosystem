package io.github.zuyanh445.nexus.skills.engine;

import io.github.zuyanh445.nexus.api.skills.ActionFactory;
import io.github.zuyanh445.nexus.api.skills.ActionRegistry;
import io.github.zuyanh445.nexus.api.skills.SkillAction;
import io.github.zuyanh445.nexus.api.skills.SkillConfigException;
import io.github.zuyanh445.nexus.api.skills.SkillLimits;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Thread-safe action registry; internal implementation of {@link ActionRegistry}. */
public final class SimpleActionRegistry implements ActionRegistry {

    private final Map<String, ActionFactory> factories = new ConcurrentHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean();

    @Override
    public void register(String type, ActionFactory factory) {
        RegistrySupport.validateName("action type", type);
        Objects.requireNonNull(factory, "factory");
        if (closed.get()) {
            throw new IllegalStateException("Action registry is closed");
        }
        if (factories.putIfAbsent(type, factory) != null) {
            throw new IllegalStateException("Action type already registered: " + type);
        }
        if (closed.get()) {
            factories.remove(type, factory);
            throw new IllegalStateException("Action registry is closed");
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

    public SkillAction parse(String type, Map<String, Object> config, SkillLimits limits) {
        ActionFactory factory = factories.get(type);
        if (factory == null) {
            throw new SkillConfigException("type", "unknown action type '" + type + "'");
        }
        return factory.parse(config, limits);
    }

    public void close() {
        if (closed.compareAndSet(false, true)) {
            factories.clear();
        }
    }
}
