package io.github.zuyanh445.nexus.api.mobs;

import io.github.zuyanh445.nexus.api.ServiceKey;
import java.util.List;
import java.util.Optional;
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
}
