package io.github.zuyanh445.nexus.api;

/**
 * Public entry point to NexusCore contracts.
 *
 * <p>NexusCore registers one implementation with Paper's {@code ServicesManager}
 * during plugin enable and removes it during disable. Consumers must not use a
 * reference after NexusCore disables.</p>
 *
 * <p>This interface and all types in its packages are free of Paper types.
 * All listed methods are safe to call from any thread unless a method says
 * otherwise. Methods that publish events or touch registrations are synchronous
 * with the caller.</p>
 */
public interface NexusApi {

    /** Nexus API contract version implemented by this API. */
    String API_VERSION = "0.1.0";

    /** Version of the running NexusCore plugin. */
    String coreVersion();

    /** Core service registry. */
    ServiceRegistry services();

    /** Core typed event bus. */
    EventBus events();
}
