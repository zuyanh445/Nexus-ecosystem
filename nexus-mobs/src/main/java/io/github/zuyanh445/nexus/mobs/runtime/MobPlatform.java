package io.github.zuyanh445.nexus.mobs.runtime;

import io.github.zuyanh445.nexus.api.mobs.BossPhase;
import io.github.zuyanh445.nexus.api.mobs.MobDefinition;
import io.github.zuyanh445.nexus.api.mobs.MobSpawnRequest;
import java.util.UUID;

/**
 * Internal Paper-facing runtime platform used by {@link MobRuntimeService}.
 *
 * <p>Implementations schedule all world, entity and player work on the
 * correct Paper thread context. The interface is not part of the public Nexus
 * API and is package-internal to the NexusMobs module.</p>
 */
public interface MobPlatform {

    /** Receives the outcome of one scheduled spawn attempt. */
    interface SpawnCallback {

        /** Entity was created, initialized and carries the PDC identity. */
        void ready(UUID entityId);

        /** Request validation rejected the spawn before a persistent entity was created. */
        void rejected(String reason);

        /** Entity creation or initialization failed and any partial entity was removed. */
        void failed(String reason);
    }

    /** Receives the outcome of one scheduled despawn attempt. */
    interface Completion {

        /** True when the entity was removed or was already gone. */
        void completed(boolean success, String reason);
    }

    /**
     * Schedules creation and full initialization of one mob entity.
     *
     * <p>Implementation contract: validate world, location, chunk, border and
     * entity type before creation; create and initialize the entity, store the
     * PDC identity, apply display name, attributes and equipment; remove any
     * partially created entity before calling {@link SpawnCallback#failed}.
     * Callbacks must be called at most once.</p>
     */
    void scheduleSpawn(
            MobDefinition definition,
            MobIdentity identity,
            MobSpawnRequest request,
            SpawnCallback callback);

    /**
     * Schedules removal of one runtime-owned entity while its runtime record
     * is still registered. The implementation must verify persistent identity
     * before removing an entity. On success it must remove the entity (or
     * confirm it is already gone) and remove its boss bar; on failure it must
     * leave the entity, its boss bar and the runtime record intact so the
     * despawn can be retried. The runtime removes the record only after a
     * successful completion.
     */
    void scheduleDespawn(UUID entityId, MobIdentity expectedIdentity, Completion completion);

    /**
     * Schedules removal of a just-created entity that could not be registered
     * (for example a duplicate or a shutdown race). Only entities whose PDC
     * identity matches are removed.
     */
    void discardEntity(UUID entityId, MobIdentity identity);

    /** Updates or creates the boss bar for one boss runtime entity. */
    void updateBossBar(UUID entityId, MobDefinition definition, double healthRatio, BossPhase phase);

    /** Removes the boss bar for one entity, hiding it from tracked viewers. */
    void removeBossBar(UUID entityId);

    /** Removes all boss bars owned by this platform. */
    void removeAllBossBars();

    /**
     * Removes one runtime-owned entity during shutdown if its PDC identity
     * still matches. Called during plugin disable on the server thread when
     * possible; implementations must not remove unrelated entities.
     */
    void cleanupEntity(UUID entityId, MobIdentity identity);
}
