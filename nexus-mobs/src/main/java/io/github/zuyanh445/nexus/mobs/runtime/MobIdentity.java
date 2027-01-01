package io.github.zuyanh445.nexus.mobs.runtime;

import io.github.zuyanh445.nexus.api.mobs.MobDefinition;
import io.github.zuyanh445.nexus.api.mobs.MobIdentifiers;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable stable NexusMobs identity stored in entity PDC data.
 *
 * <p>Persistent identity is separate from transient runtime state: PDC stores
 * the definition ID, runtime instance UUID and schema version only. Live
 * definition snapshots, boss state and boss bars are never written to PDC.</p>
 *
 * @param definitionId mob definition ID used at spawn time
 * @param instanceId unique runtime instance UUID
 */
public record MobIdentity(String definitionId, UUID instanceId) {

    /** Schema version stored with persistent identity. */
    public static final int SCHEMA_VERSION = MobDefinition.SUPPORTED_SCHEMA_VERSION;

    public MobIdentity {
        MobIdentifiers.requireNamespacedId("definitionId", definitionId);
        Objects.requireNonNull(instanceId, "instanceId");
    }
}
