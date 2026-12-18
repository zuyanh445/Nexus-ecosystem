package io.github.zuyanh445.nexus.api;

import java.util.NoSuchElementException;
import java.util.Optional;

/**
 * Typed registry for shared core services.
 *
 * <p>Implementations are thread-safe. A service identifier can have only one
 * active registration. Registering a duplicate identifier fails. Registration
 * returns a closeable handle and the registering owner must close it during
 * cleanup. Services are never automatically closed by the registry.</p>
 */
public interface ServiceRegistry {

    /**
     * Registers a service under a key.
     *
     * @throws NullPointerException if an argument is null
     * @throws IllegalStateException if the registry is closed or the key
     *     identifier is already registered
     */
    <T> ServiceRegistration register(ServiceKey<T> key, T service);

    /** Finds a service if it is registered with the same key identifier and type. */
    <T> Optional<T> find(ServiceKey<T> key);

    /**
     * Finds a required service.
     *
     * @throws NoSuchElementException if no matching service is registered
     */
    <T> T require(ServiceKey<T> key);
}
