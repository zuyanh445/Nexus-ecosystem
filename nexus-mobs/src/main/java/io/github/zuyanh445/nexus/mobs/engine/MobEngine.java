package io.github.zuyanh445.nexus.mobs.engine;

import io.github.zuyanh445.nexus.api.mobs.MobDefinition;
import io.github.zuyanh445.nexus.api.mobs.MobDespawnResult;
import io.github.zuyanh445.nexus.api.mobs.MobReloadResult;
import io.github.zuyanh445.nexus.api.mobs.MobRuntimeSnapshot;
import io.github.zuyanh445.nexus.api.mobs.MobSpawnRequest;
import io.github.zuyanh445.nexus.api.mobs.MobSpawnResult;
import io.github.zuyanh445.nexus.api.mobs.MobsApi;
import io.github.zuyanh445.nexus.mobs.config.MobDefinitionLoader;
import io.github.zuyanh445.nexus.mobs.config.MobLoadOutcome;
import io.github.zuyanh445.nexus.mobs.io.BoundedTaskExecutor;
import io.github.zuyanh445.nexus.mobs.runtime.MobRuntimeService;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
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
    private volatile MobRuntimeService runtime;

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
     * Attaches the Paper runtime coordinator used by the runtime service
     * methods. Must be called before the engine is registered as a service;
     * the runtime is closed when this engine closes.
     *
     * @throws IllegalStateException if the engine is closed or another runtime is attached
     */
    public void attachRuntime(MobRuntimeService runtimeService) {
        Objects.requireNonNull(runtimeService, "runtimeService");
        synchronized (stateLock) {
            if (closed) {
                throw new IllegalStateException("NexusMobs is disabled");
            }
            if (runtime != null && runtime != runtimeService) {
                throw new IllegalStateException("NexusMobs runtime is already attached");
            }
            runtime = runtimeService;
        }
    }

    @Override
    public CompletableFuture<MobSpawnResult> spawn(MobSpawnRequest request) {
        Objects.requireNonNull(request, "request");
        MobRuntimeService current = runtime;
        if (current == null) {
            return MobsApi.super.spawn(request);
        }
        return current.spawn(request);
    }

    @Override
    public CompletableFuture<MobDespawnResult> despawn(UUID entityId) {
        Objects.requireNonNull(entityId, "entityId");
        MobRuntimeService current = runtime;
        if (current == null) {
            return MobsApi.super.despawn(entityId);
        }
        return current.despawn(entityId);
    }

    @Override
    public List<MobRuntimeSnapshot> runtimeMobs() {
        MobRuntimeService current = runtime;
        return current == null ? List.of() : current.runtimeMobs();
    }

    @Override
    public List<MobRuntimeSnapshot> runtimeMobs(String definitionId) {
        MobRuntimeService current = runtime;
        return current == null ? List.of() : current.runtimeMobs(definitionId);
    }

    @Override
    public Optional<MobRuntimeSnapshot> runtimeMob(UUID entityId) {
        MobRuntimeService current = runtime;
        return current == null ? Optional.empty() : current.runtimeMob(entityId);
    }

    /**
     * Disables the engine, closes the attached runtime, closes the load
     * executor with a bounded wait and clears the active catalog. Idempotent.
     */
    @Override
    public void close() {
        synchronized (stateLock) {
            if (closed) {
                return;
            }
            closed = true;
        }
        MobRuntimeService currentRuntime = runtime;
        if (currentRuntime != null) {
            try {
                currentRuntime.close();
            } catch (RuntimeException ignored) {
                // Shutdown cleanup continues with executor and catalog close.
            }
        }
        loadExecutor.close(LOAD_CLOSE_TIMEOUT);
        catalog.reset();
    }
}
