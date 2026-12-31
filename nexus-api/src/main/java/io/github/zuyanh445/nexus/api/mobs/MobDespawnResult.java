package io.github.zuyanh445.nexus.api.mobs;

import java.util.Objects;
import java.util.UUID;

/**
 * Immutable outcome of one runtime despawn request.
 *
 * <p>Despawn only removes entities tracked by the NexusMobs runtime registry.
 * Unregistered or unrelated entities are never removed.</p>
 *
 * @param status despawn outcome
 * @param entityId requested entity UUID
 * @param reason failure or cleanup note; may be empty
 */
public record MobDespawnResult(Status status, UUID entityId, String reason) {

    /** Explicit despawn outcome. */
    public enum Status {
        /** The runtime record was removed and the entity was removed or already gone. */
        DESPAWNED,
        /** No NexusMobs runtime record exists for the entity UUID. */
        NOT_FOUND,
        /** Cleanup could not be scheduled or completed. */
        FAILED
    }

    public MobDespawnResult {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(entityId, "entityId");
        reason = reason == null ? "" : reason;
        if (status == Status.FAILED && reason.isBlank()) {
            throw new IllegalArgumentException("failed result requires a non-blank reason");
        }
    }

    /** True when the status is {@link Status#DESPAWNED}. */
    public boolean despawned() {
        return status == Status.DESPAWNED;
    }
}
