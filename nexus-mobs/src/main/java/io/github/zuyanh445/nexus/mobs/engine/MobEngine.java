package io.github.zuyanh445.nexus.mobs.engine;

import io.github.zuyanh445.nexus.api.mobs.MobDefinition;
import io.github.zuyanh445.nexus.api.mobs.MobReloadResult;
import io.github.zuyanh445.nexus.api.mobs.MobsApi;
import io.github.zuyanh445.nexus.mobs.config.MobDefinitionLoader;
import io.github.zuyanh445.nexus.mobs.config.MobLoadOutcome;
import io.github.zuyanh445.nexus.mobs.io.BoundedTaskExecutor;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Bounded, thread-safe implementation of {@link MobsApi}.
 *
 * <p>Definition loading and YAML parsing run on a bounded background
 * executor. The active catalog is one immutable snapshot replaced atomically
 * on a fully valid reload; a failed reload preserves the last-known-good
 * snapshot. Closing unregisters nothing itself (the module owner closes the
 * service registration first), rejects later reloads, closes the executor
 * with a bounded wait and clears the catalog.</p>
 */
public final class MobEngine implements MobsApi, AutoCloseable {

    private static final Duration LOAD_CLOSE_TIMEOUT = Duration.ofSeconds(1);

    private final MobCatalogStore catalog;
    private final MobDefinitionLoader loader;
    private final BoundedTaskExecutor loadExecutor;
    private final Object stateLock = new Object();

    private volatile boolean started;
    private volatile boolean closed;
    private volatile Path mobsDirectory;

    public MobEngine(MobLimits limits) {
        Objects.requireNonNull(limits, "limits");
        this.catalog = new MobCatalogStore();
        this.loader = new MobDefinitionLoader(limits);
        this.loadExecutor = new BoundedTaskExecutor(
                "NexusMobs-Loader", limits.maxQueuedReloadTasks());
    }

    /**
     * Starts the engine and begins the initial asynchronous definition load.
     *
     * @return future with the initial load outcome
     */
    public CompletableFuture<MobReloadResult> start(Path directory) {
        Objects.requireNonNull(directory, "directory");
        synchronized (stateLock) {
            if (closed) {
                throw new IllegalStateException("NexusMobs is disabled");
            }
            if (started) {
                throw new IllegalStateException("NexusMobs is already started");
            }
            mobsDirectory = directory.toAbsolutePath().normalize();
            started = true;
        }
        return loadDefinitions();
    }

    @Override
    public List<MobDefinition> definitions() {
        return catalog.definitions();
    }

    @Override
    public Optional<MobDefinition> definition(String id) {
        return catalog.find(id);
    }

    @Override
    public CompletableFuture<MobReloadResult> reload() {
        if (closed) {
            return CompletableFuture.failedFuture(new IllegalStateException("NexusMobs is disabled"));
        }
        if (!started) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("NexusMobs has not started"));
        }
        return loadDefinitions();
    }

    private CompletableFuture<MobReloadResult> loadDefinitions() {
        Path directory = mobsDirectory;
        if (directory == null) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("NexusMobs has not started"));
        }
        return loadExecutor.submit("load mob definitions", () -> loadAndPublish(directory));
    }

    private MobReloadResult loadAndPublish(Path directory) {
        if (closed) {
            throw new IllegalStateException("NexusMobs is disabled");
        }
        MobLoadOutcome outcome = loader.loadDirectory(directory);
        synchronized (stateLock) {
            if (closed) {
                throw new IllegalStateException("NexusMobs is disabled");
            }
            if (!outcome.success()) {
                List<String> errors = outcome.errors().isEmpty()
                        ? List.of("Unknown mob definition load failure")
                        : outcome.errors();
                return new MobReloadResult(false, catalog.size(), errors);
            }
            catalog.publish(outcome.definitions());
            return new MobReloadResult(true, catalog.size(), List.of());
        }
    }

    /**
     * Disables the engine, closes the load executor with a bounded wait and
     * clears the active catalog. Idempotent.
     */
    @Override
    public void close() {
        synchronized (stateLock) {
            if (closed) {
                return;
            }
            closed = true;
        }
        loadExecutor.close(LOAD_CLOSE_TIMEOUT);
        catalog.reset();
    }
}
