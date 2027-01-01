package io.github.zuyanh445.nexus.mobs.support;

import io.github.zuyanh445.nexus.api.mobs.BossPhase;
import io.github.zuyanh445.nexus.api.mobs.MobDefinition;
import io.github.zuyanh445.nexus.api.mobs.MobSpawnRequest;
import io.github.zuyanh445.nexus.mobs.runtime.MobIdentity;
import io.github.zuyanh445.nexus.mobs.runtime.MobPlatform;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/** Deterministic in-memory fake platform for runtime unit tests. */
public final class FakeMobPlatform implements MobPlatform {

    /** One recorded spawn call. */
    public record SpawnCall(
            MobDefinition definition,
            MobIdentity identity,
            MobSpawnRequest request,
            SpawnCallback callback) {
    }

    /** One recorded despawn call. */
    public record DespawnCall(UUID entityId, MobIdentity identity, Completion completion) {
    }

    /** One recorded cleanup call. */
    public record CleanupCall(UUID entityId, MobIdentity identity) {
    }

    /** One recorded boss bar update. */
    public record BossBarUpdate(
            UUID entityId, MobDefinition definition, double healthRatio, BossPhase phase) {
    }

    public final List<SpawnCall> spawnCalls =
            Collections.synchronizedList(new ArrayList<>());
    public final List<DespawnCall> despawnCalls =
            Collections.synchronizedList(new ArrayList<>());
    public final List<CleanupCall> discardCalls =
            Collections.synchronizedList(new ArrayList<>());
    public final List<CleanupCall> cleanupCalls =
            Collections.synchronizedList(new ArrayList<>());
    public final List<BossBarUpdate> bossBarUpdates =
            Collections.synchronizedList(new ArrayList<>());
    public final List<UUID> removedBossBars =
            Collections.synchronizedList(new ArrayList<>());
    public final AtomicInteger removeAllBossBarsCalls = new AtomicInteger();

    public volatile boolean autoReady = true;
    public volatile String rejectReason;
    public volatile String failReason;
    public volatile UUID fixedEntityId;
    public volatile RuntimeException scheduleSpawnFailure;
    public volatile boolean autoDespawnSuccess = true;
    public volatile String despawnFailureReason = "despawn failed";
    public volatile boolean holdDespawns;
    public volatile RuntimeException scheduleDespawnFailure;

    @Override
    public void scheduleSpawn(
            MobDefinition definition,
            MobIdentity identity,
            MobSpawnRequest request,
            SpawnCallback callback) {
        spawnCalls.add(new SpawnCall(definition, identity, request, callback));
        RuntimeException failure = scheduleSpawnFailure;
        if (failure != null) {
            throw failure;
        }
        if (rejectReason != null) {
            callback.rejected(rejectReason);
            return;
        }
        if (failReason != null) {
            callback.failed(failReason);
            return;
        }
        if (autoReady) {
            UUID entityId = fixedEntityId != null ? fixedEntityId : UUID.randomUUID();
            callback.ready(entityId);
        }
    }

    @Override
    public void scheduleDespawn(UUID entityId, MobIdentity expectedIdentity, Completion completion) {
        despawnCalls.add(new DespawnCall(entityId, expectedIdentity, completion));
        RuntimeException failure = scheduleDespawnFailure;
        if (failure != null) {
            throw failure;
        }
        if (holdDespawns) {
            return;
        }
        if (autoDespawnSuccess) {
            completion.completed(true, "");
        } else {
            completion.completed(false, despawnFailureReason);
        }
    }

    @Override
    public void discardEntity(UUID entityId, MobIdentity identity) {
        discardCalls.add(new CleanupCall(entityId, identity));
    }

    @Override
    public void updateBossBar(
            UUID entityId, MobDefinition definition, double healthRatio, BossPhase phase) {
        bossBarUpdates.add(new BossBarUpdate(entityId, definition, healthRatio, phase));
    }

    @Override
    public void removeBossBar(UUID entityId) {
        removedBossBars.add(entityId);
    }

    @Override
    public void removeAllBossBars() {
        removeAllBossBarsCalls.incrementAndGet();
    }

    @Override
    public void cleanupEntity(UUID entityId, MobIdentity identity) {
        cleanupCalls.add(new CleanupCall(entityId, identity));
    }

    public List<SpawnCall> spawnCallsSnapshot() {
        synchronized (spawnCalls) {
            return List.copyOf(spawnCalls);
        }
    }

    public List<BossBarUpdate> bossBarUpdatesSnapshot() {
        synchronized (bossBarUpdates) {
            return List.copyOf(bossBarUpdates);
        }
    }

    public List<CleanupCall> cleanupCallsSnapshot() {
        synchronized (cleanupCalls) {
            return List.copyOf(cleanupCalls);
        }
    }

    public List<CleanupCall> discardCallsSnapshot() {
        synchronized (discardCalls) {
            return List.copyOf(discardCalls);
        }
    }

    public boolean removedBossBar(UUID entityId) {
        synchronized (removedBossBars) {
            return removedBossBars.contains(entityId);
        }
    }
}
