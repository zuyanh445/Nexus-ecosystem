package io.github.zuyanh445.nexus.combat.engine;

import io.github.zuyanh445.nexus.api.combat.CombatRegistration;
import io.github.zuyanh445.nexus.api.combat.DamageModifier;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Thread-safe bounded modifier registry.
 *
 * <p>Snapshots are immutable sorted lists published on every change. Callers
 * read the volatile snapshot without holding a lock, so external modifier
 * evaluators are never invoked while a registry lock is held.</p>
 */
final class ModifierRegistry {

    private static final Comparator<DamageModifier> ORDER = Comparator
            .comparingInt(DamageModifier::priority)
            .thenComparingInt(modifier -> modifier.operation().ordinal())
            .thenComparing(DamageModifier::id);

    private final int maxModifiers;
    private final Map<String, DamageModifier> modifiers = new HashMap<>();
    private volatile List<DamageModifier> snapshot = List.of();

    ModifierRegistry(int maxModifiers) {
        if (maxModifiers < 1) {
            throw new IllegalArgumentException("maxModifiers must be at least 1");
        }
        this.maxModifiers = maxModifiers;
    }

    List<DamageModifier> snapshot() {
        return snapshot;
    }

    synchronized CombatRegistration register(DamageModifier modifier) {
        if (modifiers.containsKey(modifier.id())) {
            throw new IllegalStateException("Modifier already registered: " + modifier.id());
        }
        if (modifiers.size() >= maxModifiers) {
            throw new IllegalStateException(
                    "Modifier limit reached (maximum " + maxModifiers + ")");
        }
        modifiers.put(modifier.id(), modifier);
        updateSnapshot();
        AtomicBoolean active = new AtomicBoolean(true);
        return () -> {
            if (active.compareAndSet(true, false)) {
                synchronized (ModifierRegistry.this) {
                    if (modifiers.remove(modifier.id(), modifier)) {
                        updateSnapshot();
                    }
                }
            }
        };
    }

    synchronized void clear() {
        modifiers.clear();
        snapshot = List.of();
    }

    private void updateSnapshot() {
        List<DamageModifier> sorted = new ArrayList<>(modifiers.values());
        sorted.sort(ORDER);
        snapshot = List.copyOf(sorted);
    }
}
