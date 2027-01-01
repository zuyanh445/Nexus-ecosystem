package io.github.zuyanh445.nexus.api.mobs;

import java.util.Objects;
import java.util.UUID;

/**
 * Immutable outcome of one runtime spawn request.
 *
 * <p>{@link Status#SPAWNED} carries the new entity UUID and runtime instance
 * UUID. {@link Status#REJECTED} means the request failed validation before a
 * persistent entity was kept (unknown definition, unavailable world, unloaded
 * chunk, outside world border, unsupported entity type or a runtime limit).
 * {@link Status#FAILED} means entity creation or initialization failed and any
 * partially created entity was removed. Non-spawned results carry no entity or
 * instance ID and a non-blank reason.</p>
 *
 * @param status spawn outcome
 * @param definitionId requested definition ID
 * @param entityId spawned entity UUID, or null when not spawned
 * @param instanceId runtime instance UUID, or null when not spawned
 * @param reason failure or rejection reason; empty for a spawned result
 */
public record MobSpawnResult(
        Status status,
        String definitionId,
        UUID entityId,
        UUID instanceId,
        String reason) {

    /** Explicit spawn outcome. */
    public enum Status {
        /** Entity was created, initialized and registered. */
        SPAWNED,
        /** Request validation or a runtime limit rejected the spawn before creation. */
        REJECTED,
        /** Entity creation or initialization failed; partial entities were cleaned up. */
        FAILED
    }

    public MobSpawnResult {
        Objects.requireNonNull(status, "status");
        MobIdentifiers.requireNamespacedId("definitionId", definitionId);
        reason = reason == null ? "" : reason;
        if (status == Status.SPAWNED) {
            Objects.requireNonNull(entityId, "entityId");
            Objects.requireNonNull(instanceId, "instanceId");
            if (!reason.isEmpty()) {
                throw new IllegalArgumentException("spawned result must not include a reason");
            }
        } else {
            if (entityId != null || instanceId != null) {
                throw new IllegalArgumentException(
                        "non-spawned result must not include entity or instance IDs");
            }
            if (reason.isBlank()) {
                throw new IllegalArgumentException(
                        status + " result requires a non-blank reason");
            }
        }
    }

    /** True when the status is {@link Status#SPAWNED}. */
    public boolean spawned() {
        return status == Status.SPAWNED;
    }

    /** Creates a spawned result. */
    public static MobSpawnResult spawned(
            String definitionId, UUID entityId, UUID instanceId) {
        return new MobSpawnResult(Status.SPAWNED, definitionId, entityId, instanceId, "");
    }

    /** Creates a rejected result. */
    public static MobSpawnResult rejected(String definitionId, String reason) {
        return new MobSpawnResult(Status.REJECTED, definitionId, null, null, reason);
    }

    /** Creates a failed result. */
    public static MobSpawnResult failed(String definitionId, String reason) {
        return new MobSpawnResult(Status.FAILED, definitionId, null, null, reason);
    }
}
