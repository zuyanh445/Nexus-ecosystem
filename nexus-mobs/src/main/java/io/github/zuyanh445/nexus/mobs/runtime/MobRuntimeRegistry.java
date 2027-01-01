package io.github.zuyanh445.nexus.mobs.runtime;

import io.github.zuyanh445.nexus.api.mobs.MobRuntimeSnapshot;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Bounded, thread-safe in-memory registry of active NexusMobs runtime records.
 *
 * <p>Registration rejects duplicate entity UUIDs, duplicate runtime instance
 * UUIDs, closed registries and limit violations atomically. Snapshots are
 * immutable and ordered by entity UUID string. The registry is a rebuildable
 * cache; PDC on the entity is the authoritative persistent identity.</p>
 */
public final class MobRuntimeRegistry {

    /** Registration outcome. */
    public enum Registration {
        /** Record registered. */
        REGISTERED,
        /** An active record already uses this entity UUID. */
        DUPLICATE_ENTITY,
        /** An active record already uses this runtime instance UUID. */
        DUPLICATE_INSTANCE,
        /** Global active mob limit reached. */
        LIMIT_TOTAL,
        /** Per-definition active mob limit reached. */
        LIMIT_DEFINITION,
        /** Per-world active mob limit reached. */
        LIMIT_WORLD,
        /** Registry is closed. */
        CLOSED
    }

    private static final Comparator<MobRuntimeSnapshot> SNAPSHOT_ORDER =
            Comparator.comparing(snapshot -> snapshot.entityId().toString());

    private final MobRuntimeLimits limits;
    private final Map<UUID, MobRuntimeRecord> byEntity = new HashMap<>();
    private final Map<UUID, UUID> entityByInstance = new HashMap<>();
    private boolean closed;

    public MobRuntimeRegistry(MobRuntimeLimits limits) {
        this.limits = Objects.requireNonNull(limits, "limits");
    }

    /** Registers a runtime record atomically when limits allow it. */
    public synchronized Registration register(MobRuntimeRecord record) {
        Objects.requireNonNull(record, "record");
        if (closed) {
            return Registration.CLOSED;
        }
        if (byEntity.containsKey(record.entityId())) {
            return Registration.DUPLICATE_ENTITY;
        }
        if (entityByInstance.containsKey(record.identity().instanceId())) {
            return Registration.DUPLICATE_INSTANCE;
        }
        if (byEntity.size() >= limits.maxActiveMobs()) {
            return Registration.LIMIT_TOTAL;
        }
        if (countByDefinitionLocked(record.identity().definitionId())
                >= limits.maxActivePerDefinition()) {
            return Registration.LIMIT_DEFINITION;
        }
        if (countByWorldLocked(record.worldName()) >= limits.maxActivePerWorld()) {
            return Registration.LIMIT_WORLD;
        }
        byEntity.put(record.entityId(), record);
        entityByInstance.put(record.identity().instanceId(), record.entityId());
        return Registration.REGISTERED;
    }

    /** Removes and returns the record for an entity UUID. */
    public synchronized Optional<MobRuntimeRecord> remove(UUID entityId) {
        if (entityId == null) {
            return Optional.empty();
        }
        MobRuntimeRecord record = byEntity.remove(entityId);
        if (record != null) {
            entityByInstance.remove(record.identity().instanceId());
        }
        return Optional.ofNullable(record);
    }

    /** Finds the active record for an entity UUID. */
    public synchronized Optional<MobRuntimeRecord> find(UUID entityId) {
        if (entityId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(byEntity.get(entityId));
    }

    /** True when an active record exists for the entity UUID. */
    public synchronized boolean contains(UUID entityId) {
        return entityId != null && byEntity.containsKey(entityId);
    }

    /** Number of active records. */
    public synchronized int size() {
        return byEntity.size();
    }

    /** Number of active records for one definition ID. */
    public synchronized int countByDefinition(String definitionId) {
        if (definitionId == null) {
            return 0;
        }
        return countByDefinitionLocked(definitionId);
    }

    /** Number of active records for one world name. */
    public synchronized int countByWorld(String worldName) {
        if (worldName == null) {
            return 0;
        }
        return countByWorldLocked(worldName);
    }

    /** Immutable snapshots ordered by entity UUID string. */
    public synchronized List<MobRuntimeSnapshot> snapshots() {
        List<MobRuntimeSnapshot> snapshots = new ArrayList<>(byEntity.size());
        for (MobRuntimeRecord record : byEntity.values()) {
            snapshots.add(record.snapshot());
        }
        snapshots.sort(SNAPSHOT_ORDER);
        return List.copyOf(snapshots);
    }

    /** Immutable snapshots for one definition ID ordered by entity UUID string. */
    public synchronized List<MobRuntimeSnapshot> snapshots(String definitionId) {
        if (definitionId == null) {
            return List.of();
        }
        List<MobRuntimeSnapshot> snapshots = new ArrayList<>();
        for (MobRuntimeRecord record : byEntity.values()) {
            if (record.identity().definitionId().equals(definitionId)) {
                snapshots.add(record.snapshot());
            }
        }
        snapshots.sort(SNAPSHOT_ORDER);
        return List.copyOf(snapshots);
    }

    /** Snapshot for one entity UUID. */
    public synchronized Optional<MobRuntimeSnapshot> snapshot(UUID entityId) {
        if (entityId == null) {
            return Optional.empty();
        }
        MobRuntimeRecord record = byEntity.get(entityId);
        return record == null ? Optional.empty() : Optional.of(record.snapshot());
    }

    /** Stops accepting registrations and returns all active records, clearing the registry. */
    public synchronized List<MobRuntimeRecord> drainAll() {
        closed = true;
        List<MobRuntimeRecord> records = new ArrayList<>(byEntity.values());
        records.sort(Comparator.comparing(record -> record.entityId().toString()));
        byEntity.clear();
        entityByInstance.clear();
        return List.copyOf(records);
    }

    /** Closes the registry; later registrations are rejected. */
    public synchronized void close() {
        closed = true;
    }

    /** True when the registry is closed. */
    public synchronized boolean isClosed() {
        return closed;
    }

    private int countByDefinitionLocked(String definitionId) {
        int count = 0;
        for (MobRuntimeRecord record : byEntity.values()) {
            if (record.identity().definitionId().equals(definitionId)) {
                count++;
            }
        }
        return count;
    }

    private int countByWorldLocked(String worldName) {
        int count = 0;
        for (MobRuntimeRecord record : byEntity.values()) {
            if (record.worldName().equals(worldName)) {
                count++;
            }
        }
        return count;
    }
}
