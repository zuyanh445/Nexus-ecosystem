package io.github.zuyanh445.nexus.core;

import io.github.zuyanh445.nexus.api.EventBus;
import io.github.zuyanh445.nexus.api.NexusApi;
import io.github.zuyanh445.nexus.api.ServiceRegistry;
import java.util.Objects;

/** NexusCore implementation of the public API facade. */
public final class CoreNexusApi implements NexusApi {

    private final String coreVersion;
    private final ServiceRegistry services;
    private final EventBus events;

    public CoreNexusApi(String coreVersion, ServiceRegistry services, EventBus events) {
        this.coreVersion = Objects.requireNonNull(coreVersion, "coreVersion");
        this.services = Objects.requireNonNull(services, "services");
        this.events = Objects.requireNonNull(events, "events");
    }

    @Override
    public String coreVersion() {
        return coreVersion;
    }

    @Override
    public ServiceRegistry services() {
        return services;
    }

    @Override
    public EventBus events() {
        return events;
    }
}
