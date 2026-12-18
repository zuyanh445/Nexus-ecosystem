package io.github.zuyanh445.nexus.core.storage;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * Minimal storage lifecycle abstraction for M0.
 *
 * <p>M0 supports only SQLite. Gameplay data access contracts are added when a
 * gameplay module needs them. All operations are asynchronous and never block
 * the caller while database work runs.</p>
 */
public interface StorageBackend extends AutoCloseable {

    Duration DEFAULT_CLOSE_TIMEOUT = Duration.ofSeconds(5);

    /** Backend name, for example {@code sqlite}. */
    String type();

    /** Starts initialization asynchronously. The returned future can be called once safely. */
    CompletableFuture<Void> initialize();

    /** Runs a lightweight database health check off the server thread. */
    CompletableFuture<Boolean> ping();

    /** Reads the schema version from the database off the server thread. */
    CompletableFuture<Integer> schemaVersion();

    /** True after initialization succeeds and before close starts. */
    boolean isReady();

    /** Last fatal storage failure, or null when none was recorded. */
    Throwable failure();

    /**
     * Stops accepting work and closes resources with a bounded wait.
     *
     * @param timeout maximum graceful drain wait before safe cancellation
     * @return true if the worker terminated before this method returned
     */
    boolean close(Duration timeout);

    /** Closes using the default bounded timeout. */
    @Override
    default void close() {
        close(DEFAULT_CLOSE_TIMEOUT);
    }
}
