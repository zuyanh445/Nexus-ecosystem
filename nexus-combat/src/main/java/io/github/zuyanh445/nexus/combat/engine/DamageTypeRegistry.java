package io.github.zuyanh445.nexus.combat.engine;

import io.github.zuyanh445.nexus.api.combat.CombatRegistration;
import io.github.zuyanh445.nexus.api.combat.DamageType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** Thread-safe built-in and custom damage type registry with bounded registration. */
final class DamageTypeRegistry {

    private final int maxTypes;
    private final Map<String, DamageType> custom = new LinkedHashMap<>();
    private final List<DamageType> builtIns = DamageType.builtIns();
    private final Set<String> builtInIds;

    DamageTypeRegistry(int maxTypes) {
        if (maxTypes < 1) {
            throw new IllegalArgumentException("maxTypes must be at least 1");
        }
        this.maxTypes = maxTypes;
        Set<String> ids = new LinkedHashSet<>();
        for (DamageType type : builtIns) {
            ids.add(type.id());
        }
        this.builtInIds = Collections.unmodifiableSet(ids);
    }

    synchronized boolean isSupported(DamageType type) {
        return type.isBuiltIn() || custom.containsKey(type.id());
    }

    synchronized List<DamageType> snapshot() {
        List<DamageType> all = new ArrayList<>(builtIns);
        custom.values().stream()
                .sorted(java.util.Comparator.comparing(DamageType::id))
                .forEach(all::add);
        return List.copyOf(all);
    }

    synchronized Set<DamageType> supportedSet() {
        Set<DamageType> all = new LinkedHashSet<>(builtIns);
        custom.values().stream()
                .sorted(java.util.Comparator.comparing(DamageType::id))
                .forEach(all::add);
        return Collections.unmodifiableSet(all);
    }

    synchronized CombatRegistration register(DamageType type) {
        if (type.isBuiltIn() || builtInIds.contains(type.id()) || custom.containsKey(type.id())) {
            throw new IllegalStateException("Damage type already registered: " + type.id());
        }
        if (builtIns.size() + custom.size() >= maxTypes) {
            throw new IllegalStateException(
                    "Damage type limit reached (maximum " + maxTypes + ")");
        }
        custom.put(type.id(), type);
        AtomicBoolean active = new AtomicBoolean(true);
        return () -> {
            if (active.compareAndSet(true, false)) {
                synchronized (DamageTypeRegistry.this) {
                    custom.remove(type.id(), type);
                }
            }
        };
    }

    synchronized void clearCustom() {
        custom.clear();
    }
}
