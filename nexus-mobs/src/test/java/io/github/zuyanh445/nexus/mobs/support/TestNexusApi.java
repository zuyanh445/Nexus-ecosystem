package io.github.zuyanh445.nexus.mobs.support;

import io.github.zuyanh445.nexus.api.EventBus;
import io.github.zuyanh445.nexus.api.NexusApi;
import io.github.zuyanh445.nexus.api.NexusEvent;
import io.github.zuyanh445.nexus.api.ServiceKey;
import io.github.zuyanh445.nexus.api.ServiceRegistration;
import io.github.zuyanh445.nexus.api.ServiceRegistry;
import io.github.zuyanh445.nexus.api.Subscription;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** Minimal fake NexusCore API for module lifecycle tests. */
public final class TestNexusApi implements NexusApi {

    private final FakeServiceRegistry services = new FakeServiceRegistry();
    private final EventBus events = new EventBus() {
        @Override
        public <T extends NexusEvent> Subscription subscribe(
                Class<T> eventType, Consumer<? super T> listener) {
            Objects.requireNonNull(eventType, "eventType");
            Objects.requireNonNull(listener, "listener");
            return () -> {
            };
        }

        @Override
        public void publish(NexusEvent event) {
            Objects.requireNonNull(event, "event");
        }
    };

    @Override
    public String coreVersion() {
        return "0.1.0-SNAPSHOT";
    }

    @Override
    public ServiceRegistry services() {
        return services;
    }

    @Override
    public EventBus events() {
        return events;
    }

    public FakeServiceRegistry registry() {
        return services;
    }

    /** Simple typed registry recording closed registrations. */
    public static final class FakeServiceRegistry implements ServiceRegistry {

        private final Map<String, Object> entries = new ConcurrentHashMap<>();
        private final AtomicInteger closedRegistrations = new AtomicInteger();

        @Override
        public <T> ServiceRegistration register(ServiceKey<T> key, T service) {
            if (entries.putIfAbsent(key.id(), service) != null) {
                throw new IllegalStateException("Service already registered: " + key.id());
            }
            AtomicInteger closedForThis = new AtomicInteger();
            return () -> {
                if (entries.remove(key.id(), service) && closedForThis.compareAndSet(0, 1)) {
                    closedRegistrations.incrementAndGet();
                }
            };
        }

        @Override
        public <T> Optional<T> find(ServiceKey<T> key) {
            Object service = entries.get(key.id());
            if (service == null || !key.type().isInstance(service)) {
                return Optional.empty();
            }
            return Optional.of(key.type().cast(service));
        }

        @Override
        public <T> T require(ServiceKey<T> key) {
            return find(key).orElseThrow(
                    () -> new NoSuchElementException("Missing service " + key.id()));
        }

        public int closedRegistrations() {
            return closedRegistrations.get();
        }
    }
}
