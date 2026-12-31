package io.github.zuyanh445.nexus.api.mobs;

import java.util.Objects;
import java.util.UUID;

/**
 * Immutable snapshot of one active NexusMobs runtime record.
 *
 * <p>Contains transient registry state only (no live Bukkit or Paper objects).
 * {@code phase} is {@code null} for non-boss mobs and the current boss phase
 * for boss mobs. Persistent identity lives in the entity's PersistentDataContainer;
 * this snapshot is a rebuildable runtime view.</p>
 *
 * @param entityId entity UUID
 * @param instanceId runtime instance UUID
 * @param definitionId mob definition ID used at spawn time
 * @param phase current boss phase, or null for a non-boss mob
 */
public record MobRuntimeSnapshot(
        UUID entityId,
        UUID instanceId,
        String definitionId,
        BossPhase phase) {

    public MobRuntimeSnapshot {
        Objects.requireNonNull(entityId, "entityId");
        Objects.requireNonNull(instanceId, "instanceId");
        MobIdentifiers.requireNamespacedId("definitionId", definitionId);
    }
}
