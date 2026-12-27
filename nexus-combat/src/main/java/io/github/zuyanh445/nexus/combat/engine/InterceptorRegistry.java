package io.github.zuyanh445.nexus.combat.engine;

import io.github.zuyanh445.nexus.api.combat.CombatRegistration;
import io.github.zuyanh445.nexus.api.combat.PreApplicationInterceptor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Thread-safe bounded pre-application interceptor registry.
 *
 * <p>Snapshots are immutable sorted lists published on every change. Sorting
 * is ascending priority, then ascending namespaced ID. Callers read the
 * volatile snapshot without holding a lock, so interceptors never run while a
 * registry lock is held.</p>
 */
final class InterceptorRegistry {

    private static final Comparator<PreApplicationInterceptor> ORDER = Comparator
            .comparingInt(PreApplicationInterceptor::priority)
            .thenComparing(PreApplicationInterceptor::id);

    private final int maxInterceptors;
    private final Map<String, PreApplicationInterceptor> interceptors = new HashMap<>();
    private volatile List<PreApplicationInterceptor> snapshot = List.of();

    InterceptorRegistry(int maxInterceptors) {
        if (maxInterceptors < 1) {
            throw new IllegalArgumentException("maxInterceptors must be at least 1");
        }
        this.maxInterceptors = maxInterceptors;
    }

    List<PreApplicationInterceptor> snapshot() {
        return snapshot;
    }

    synchronized CombatRegistration register(PreApplicationInterceptor interceptor) {
        if (interceptors.containsKey(interceptor.id())) {
            throw new IllegalStateException(
                    "Interceptor already registered: " + interceptor.id());
        }
        if (interceptors.size() >= maxInterceptors) {
            throw new IllegalStateException(
                    "Interceptor limit reached (maximum " + maxInterceptors + ")");
        }
        interceptors.put(interceptor.id(), interceptor);
        updateSnapshot();
        AtomicBoolean active = new AtomicBoolean(true);
        return () -> {
            if (active.compareAndSet(true, false)) {
                synchronized (InterceptorRegistry.this) {
                    if (interceptors.remove(interceptor.id(), interceptor)) {
                        updateSnapshot();
                    }
                }
            }
        };
    }

    synchronized void clear() {
        interceptors.clear();
        snapshot = List.of();
    }

    private void updateSnapshot() {
        List<PreApplicationInterceptor> sorted = new ArrayList<>(interceptors.values());
        sorted.sort(ORDER);
        snapshot = List.copyOf(sorted);
    }
}
