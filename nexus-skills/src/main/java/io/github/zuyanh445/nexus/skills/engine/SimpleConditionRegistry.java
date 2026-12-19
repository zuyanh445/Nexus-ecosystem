package io.github.zuyanh445.nexus.skills.engine;

import io.github.zuyanh445.nexus.api.skills.ConditionFactory;
import io.github.zuyanh445.nexus.api.skills.ConditionRegistry;
import io.github.zuyanh445.nexus.api.skills.SkillCondition;
import io.github.zuyanh445.nexus.api.skills.SkillConfigException;
import io.github.zuyanh445.nexus.api.skills.SkillLimits;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Thread-safe condition registry; internal implementation of {@link ConditionRegistry}. */
public final class SimpleConditionRegistry implements ConditionRegistry {

    private final Map<String, ConditionFactory> factories = new ConcurrentHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean();

    @Override
    public void register(String type, ConditionFactory factory) {
        RegistrySupport.validateName("condition type", type);
        Objects.requireNonNull(factory, "factory");
        if (closed.get()) {
            throw new IllegalStateException("Condition registry is closed");
        }
        if (factories.putIfAbsent(type, factory) != null) {
            throw new IllegalStateException("Condition type already registered: " + type);
        }
        if (closed.get()) {
            factories.remove(type, factory);
            throw new IllegalStateException("Condition registry is closed");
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

    public SkillCondition parse(String type, Map<String, Object> config, SkillLimits limits) {
        ConditionFactory factory = factories.get(type);
        if (factory == null) {
            throw new SkillConfigException("type", "unknown condition type '" + type + "'");
        }
        return factory.parse(config, limits);
    }

    public void close() {
        if (closed.compareAndSet(false, true)) {
            factories.clear();
        }
    }
}
