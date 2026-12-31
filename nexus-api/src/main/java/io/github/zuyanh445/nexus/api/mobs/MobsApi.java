package io.github.zuyanh445.nexus.api.mobs;

import io.github.zuyanh445.nexus.api.ServiceKey;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Public Paper-free NexusMobs service contract.
 *
 * <p>NexusMobs registers one implementation in the NexusCore service registry
 * under {@link #SERVICE_KEY} during plugin enable and removes it during
 * disable. Consumers must not use a reference after NexusMobs disables.</p>
 *
 * <p>All methods are thread-safe. Definitions and catalogs are immutable
 * snapshots that contain no live Bukkit or Paper objects. Reloading reads and
 * validates everything off-thread; a successful reload replaces the active
 * snapshot atomically and a failed reload keeps the last-known-good catalog
 * unchanged.</p>
 */
public interface MobsApi {

    /** Core service key for the NexusMobs service. */
    ServiceKey<MobsApi> SERVICE_KEY = ServiceKey.of("nexus", "mobs", MobsApi.class);

    /**
     * Returns an immutable snapshot of active definitions ordered by mob ID.
     */
    List<MobDefinition> definitions();

    /**
     * Finds an active mob definition by ID.
     *
     * @return the immutable definition, or empty when the ID is null or unknown
     */
    Optional<MobDefinition> definition(String id);

    /**
     * Reloads all mob definitions from the module mobs directory on a bounded
     * background worker.
     *
     * <p>Every {@code .yml} file is parsed and validated, duplicate mob IDs
     * across files are rejected, and the complete candidate catalog is
     * published atomically only when the whole set is valid. If any file
     * fails, the last-known-good catalog stays active and the returned result
     * contains bounded actionable errors.</p>
     *
     * @return future completed with the reload outcome; fails with
     *     {@link IllegalStateException} when the engine is disabled or not
     *     started, or with
     *     {@link java.util.concurrent.RejectedExecutionException} when the
     *     reload queue is full
     */
    CompletableFuture<MobReloadResult> reload();

    /**
     * Spawns one mob from an active definition at the supplied location.
     *
     * <p>Entity creation, PDC identity storage, attribute/equipment/display
     * name application and runtime registration happen on the Paper scheduler
     * context that owns the spawn location. Runtime records are registered
     * only after successful initialization; partial entities are removed on
     * failure. The returned future completes with a {@link MobSpawnResult}
     * for all domain outcomes and fails with {@link IllegalStateException}
     * when NexusMobs is disabled, or with
     * {@link UnsupportedOperationException} when the implementation has no
     * attached runtime.</p>
     *
     * <p>The default implementation reports that spawning is unsupported so
     * existing M2.2-1 implementations remain source and binary compatible.</p>
     *
     * @throws NullPointerException if {@code request} is null
     */
    default CompletableFuture<MobSpawnResult> spawn(MobSpawnRequest request) {
        Objects.requireNonNull(request, "request");
        return CompletableFuture.failedFuture(
                new UnsupportedOperationException("Spawning is not supported by this MobsApi implementation"));
    }

    /**
     * Removes one runtime-tracked mob and its runtime record.
     *
     * <p>Only entities registered by the NexusMobs runtime are removed;
     * unrelated entities are never touched. The returned future completes with
     * a {@link MobDespawnResult} for all domain outcomes and fails with
     * {@link IllegalStateException} when NexusMobs is disabled, or with
     * {@link UnsupportedOperationException} when the implementation has no
     * attached runtime.</p>
     *
     * @throws NullPointerException if {@code entityId} is null
     */
    default CompletableFuture<MobDespawnResult> despawn(UUID entityId) {
        Objects.requireNonNull(entityId, "entityId");
        return CompletableFuture.failedFuture(
                new UnsupportedOperationException("Despawning is not supported by this MobsApi implementation"));
    }

    /**
     * Returns an immutable snapshot of active runtime records ordered by entity
     * UUID string. Contains no live Bukkit or Paper objects.
     */
    default List<MobRuntimeSnapshot> runtimeMobs() {
        return List.of();
    }

    /**
     * Returns immutable runtime snapshots for one definition ID ordered by
     * entity UUID string. Returns an empty list for null or unknown IDs.
     */
    default List<MobRuntimeSnapshot> runtimeMobs(String definitionId) {
        return List.of();
    }

    /**
     * Finds one active runtime record by entity UUID.
     *
     * @return the immutable snapshot, or empty when the UUID is null or unknown
     */
    default Optional<MobRuntimeSnapshot> runtimeMob(UUID entityId) {
        return Optional.empty();
    }
}
