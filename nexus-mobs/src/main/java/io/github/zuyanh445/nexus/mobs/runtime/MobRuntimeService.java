package io.github.zuyanh445.nexus.mobs.runtime;

import io.github.zuyanh445.nexus.api.NexusApi;
import io.github.zuyanh445.nexus.api.mobs.BossPhase;
import io.github.zuyanh445.nexus.api.mobs.BossTransitionResult;
import io.github.zuyanh445.nexus.api.mobs.MobDefinition;
import io.github.zuyanh445.nexus.api.mobs.MobDespawnResult;
import io.github.zuyanh445.nexus.api.mobs.MobRuntimeSnapshot;
import io.github.zuyanh445.nexus.api.mobs.MobSpawnRequest;
import io.github.zuyanh445.nexus.api.mobs.MobSpawnResult;
import io.github.zuyanh445.nexus.api.skills.SkillLocation;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Paper-free runtime coordinator for spawning, registry state, boss
 * transitions and optional integration dispatch.
 *
 * <p>All entity and world work is delegated to a {@link MobPlatform}
 * implementation on the correct Paper scheduler context. This class owns the
 * bounded runtime registry, spawn/despawn limits, pending-operation tracking,
 * lifecycle callbacks and shutdown cleanup. Pending spawn and despawn futures
 * are completed on close, records are drained and every runtime-owned entity
 * and boss bar is cleaned up.</p>
 */
public final class MobRuntimeService implements AutoCloseable {

    private final Object lock = new Object();
    private final MobRuntimeRegistry registry;
    private final Function<String, Optional<MobDefinition>> definitions;
    private final MobPlatform platform;
    private final MobRuntimeLimits limits;
    private final MobSkillDispatcher skills;
    private final MobCombatIntegration combat;
    private final Logger logger;
    private final Set<PendingSpawn> pendingSpawns = new HashSet<>();
    private final Set<PendingDespawn> pendingDespawns = new HashSet<>();
    private volatile boolean closed;

    public MobRuntimeService(
            NexusApi api,
            Function<String, Optional<MobDefinition>> definitions,
            MobPlatform platform,
            MobRuntimeLimits limits,
            Logger logger) {
        Objects.requireNonNull(api, "api");
        this.definitions = Objects.requireNonNull(definitions, "definitions");
        this.platform = Objects.requireNonNull(platform, "platform");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.registry = new MobRuntimeRegistry(limits);
        this.skills = new MobSkillDispatcher(api, logger);
        this.combat = new MobCombatIntegration(api, logger);
        this.skills.registerTriggers();
    }

    /** Spawns one mob from an active definition at the requested location. */
    public CompletableFuture<MobSpawnResult> spawn(MobSpawnRequest request) {
        Objects.requireNonNull(request, "request");
        synchronized (lock) {
            if (closed) {
                return CompletableFuture.failedFuture(
                        new IllegalStateException("NexusMobs is disabled"));
            }
        }
        MobDefinition definition;
        try {
            definition = definitions.apply(request.definitionId()).orElse(null);
        } catch (RuntimeException error) {
            definition = null;
        }
        if (definition == null) {
            return CompletableFuture.completedFuture(MobSpawnResult.rejected(
                    request.definitionId(),
                    "Unknown mob definition '" + request.definitionId() + "'"));
        }
        PendingSpawn pending;
        MobSpawnResult precheckFailure;
        synchronized (lock) {
            if (closed) {
                return CompletableFuture.failedFuture(
                        new IllegalStateException("NexusMobs is disabled"));
            }
            if (pendingOperationCountLocked() >= limits.maxPendingOperations()) {
                precheckFailure = MobSpawnResult.rejected(
                        request.definitionId(),
                        "Spawn queue is full (maximum " + limits.maxPendingOperations() + ")");
                pending = null;
            } else {
                String limitReason = precheckLimitsLocked(request, definition);
                if (limitReason != null) {
                    precheckFailure = MobSpawnResult.rejected(request.definitionId(), limitReason);
                    pending = null;
                } else {
                    precheckFailure = null;
                    pending = new PendingSpawn(
                            definition.id(),
                            definition,
                            new MobIdentity(definition.id(), UUID.randomUUID()),
                            request);
                    pendingSpawns.add(pending);
                }
            }
        }
        if (precheckFailure != null) {
            return CompletableFuture.completedFuture(precheckFailure);
        }
        MobIdentity identity = pending.identity;
        MobPlatform.SpawnCallback callback = new MobPlatform.SpawnCallback() {
            @Override
            public void ready(UUID entityId) {
                handleSpawnReady(pending, entityId);
            }

            @Override
            public void rejected(String reason) {
                settleSpawn(pending, MobSpawnResult.rejected(
                        pending.definitionId, nonBlank(reason, "Spawn request was rejected")));
            }

            @Override
            public void failed(String reason) {
                settleSpawn(pending, MobSpawnResult.failed(
                        pending.definitionId, nonBlank(reason, "Mob spawn failed")));
            }
        };
        try {
            platform.scheduleSpawn(definition, identity, request, callback);
        } catch (RuntimeException error) {
            settleSpawn(pending, MobSpawnResult.failed(
                    pending.definitionId, "Failed to schedule mob spawn: " + message(error)));
        }
        return pending.future;
    }

    private void handleSpawnReady(PendingSpawn pending, UUID entityId) {
        if (entityId == null) {
            settleSpawn(pending, MobSpawnResult.failed(
                    pending.definitionId, "Spawned entity UUID was null"));
            return;
        }
        MobRuntimeRecord record = new MobRuntimeRecord(
                entityId, pending.identity, pending.definition, pending.request.world());
        MobSpawnResult result;
        boolean registered = false;
        boolean discard = false;
        synchronized (lock) {
            if (pending.settled) {
                discard = true;
                result = null;
            } else if (closed) {
                pending.settled = true;
                pendingSpawns.remove(pending);
                discard = true;
                result = MobSpawnResult.failed(pending.definitionId, "NexusMobs is disabled");
            } else {
                MobRuntimeRegistry.Registration registration = registry.register(record);
                pending.settled = true;
                pendingSpawns.remove(pending);
                if (registration == MobRuntimeRegistry.Registration.REGISTERED) {
                    registered = true;
                    result = MobSpawnResult.spawned(
                            pending.definitionId, entityId, pending.identity.instanceId());
                } else {
                    discard = true;
                    result = MobSpawnResult.failed(
                            pending.definitionId, registrationFailureReason(registration));
                }
            }
        }
        if (discard) {
            runPlatform(() -> platform.discardEntity(entityId, pending.identity), "discard entity");
        }
        if (result == null) {
            return;
        }
        if (registered && !closed) {
            try {
                if (record.boss()) {
                    platform.updateBossBar(entityId, record.definition(), 1.0, record.phase());
                }
                skills.dispatch(
                        MobLifecycleTrigger.MOB_SPAWN,
                        record,
                        entityId,
                        skillLocation(pending.request),
                        Map.of());
            } catch (RuntimeException error) {
                logger.log(Level.FINE, "Post-spawn runtime work failed for '"
                        + pending.definitionId + "'", error);
            }
        }
        pending.future.complete(result);
    }

    private void settleSpawn(PendingSpawn pending, MobSpawnResult result) {
        synchronized (lock) {
            if (pending.settled) {
                return;
            }
            pending.settled = true;
            pendingSpawns.remove(pending);
        }
        pending.future.complete(result);
    }

    /** Removes one runtime-tracked mob and its runtime record. */
    public CompletableFuture<MobDespawnResult> despawn(UUID entityId) {
        Objects.requireNonNull(entityId, "entityId");
        MobRuntimeRecord record;
        PendingDespawn pending;
        synchronized (lock) {
            if (closed) {
                return CompletableFuture.failedFuture(
                        new IllegalStateException("NexusMobs is disabled"));
            }
            for (PendingDespawn inProgress : pendingDespawns) {
                if (inProgress.entityId.equals(entityId)) {
                    return CompletableFuture.completedFuture(new MobDespawnResult(
                            MobDespawnResult.Status.FAILED,
                            entityId,
                            "Despawn is already in progress for this entity"));
                }
            }
            record = registry.find(entityId).orElse(null);
            if (record == null) {
                return CompletableFuture.completedFuture(new MobDespawnResult(
                        MobDespawnResult.Status.NOT_FOUND,
                        entityId,
                        "Entity is not a registered NexusMobs runtime instance"));
            }
            if (pendingOperationCountLocked() >= limits.maxPendingOperations()) {
                return CompletableFuture.completedFuture(new MobDespawnResult(
                        MobDespawnResult.Status.FAILED,
                        entityId,
                        "Runtime operation queue is full (maximum "
                                + limits.maxPendingOperations() + ")"));
            }
            pending = new PendingDespawn(entityId, record.identity());
            pendingDespawns.add(pending);
        }
        PendingDespawn operation = pending;
        try {
            platform.scheduleDespawn(
                    entityId,
                    record.identity(),
                    (success, reason) -> settleDespawn(operation, success, reason));
        } catch (RuntimeException error) {
            settleDespawn(
                    operation, false, "Failed to schedule despawn: " + message(error));
        }
        return operation.future;
    }

    private void settleDespawn(PendingDespawn pending, boolean success, String reason) {
        synchronized (lock) {
            if (pending.settled) {
                return;
            }
            pending.settled = true;
            pendingDespawns.remove(pending);
            if (success) {
                removeRecordLocked(pending.entityId);
            }
        }
        if (success) {
            runPlatform(() -> platform.removeBossBar(pending.entityId), "remove boss bar");
            pending.future.complete(new MobDespawnResult(
                    MobDespawnResult.Status.DESPAWNED,
                    pending.entityId,
                    reason == null ? "" : reason));
        } else {
            pending.future.complete(new MobDespawnResult(
                    MobDespawnResult.Status.FAILED,
                    pending.entityId,
                    nonBlank(reason, "Despawn failed")));
        }
    }

    /**
     * Claims and cleans one dead runtime mob.
     *
     * @return the removed record exactly once, for death drops; empty for
     *     duplicate or unknown death events
     */
    public Optional<MobRuntimeRecord> claimDeath(UUID entityId, SkillLocation deathLocation) {
        if (entityId == null) {
            return Optional.empty();
        }
        MobRuntimeRecord record;
        synchronized (lock) {
            if (closed) {
                return Optional.empty();
            }
            record = removeRecordLocked(entityId);
        }
        if (record == null) {
            return Optional.empty();
        }
        runPlatform(() -> platform.removeBossBar(entityId), "remove boss bar");
        skills.dispatch(MobLifecycleTrigger.MOB_DEATH, record, entityId, deathLocation, Map.of());
        return Optional.of(record);
    }

    /**
     * Cleans one runtime mob removed outside death or despawn (unload, entity
     * discard, explosion, external removal).
     *
     * @return true when a runtime record existed and was removed
     */
    public boolean handleExternalRemoval(UUID entityId) {
        if (entityId == null) {
            return false;
        }
        MobRuntimeRecord record;
        synchronized (lock) {
            record = removeRecordLocked(entityId);
        }
        if (record == null) {
            return false;
        }
        runPlatform(() -> platform.removeBossBar(entityId), "remove boss bar");
        return true;
    }

    /**
     * Evaluates a boss health change and updates the boss bar.
     *
     * @return the transition result when the entity is a tracked boss
     */
    public Optional<BossTransitionResult> handleBossHealthChange(
            UUID entityId, double healthRatio, long tick, SkillLocation location) {
        if (entityId == null) {
            return Optional.empty();
        }
        MobRuntimeRecord record;
        synchronized (lock) {
            if (closed) {
                return Optional.empty();
            }
            record = registry.find(entityId).orElse(null);
        }
        if (record == null || !record.boss() || record.isRemoved()) {
            return Optional.empty();
        }
        Optional<BossTransitionResult> evaluation =
                record.evaluateBoss(healthRatio, tick, true, false);
        if (evaluation.isEmpty()) {
            return Optional.empty();
        }
        if (!isRegistered(entityId) || record.isRemoved()) {
            return Optional.empty();
        }
        BossPhase currentPhase = record.phase();
        runPlatform(() -> platform.updateBossBar(
                entityId, record.definition(), healthRatio, currentPhase), "update boss bar");
        if (evaluation.get().transitioned() && isRegistered(entityId) && !record.isRemoved()) {
            skills.dispatch(
                    MobLifecycleTrigger.MOB_PHASE_TRANSITION,
                    record,
                    entityId,
                    location,
                    Map.of(
                            "phase", currentPhase.name(),
                            "previous_phase", evaluation.get().previousPhase().name()));
        }
        return evaluation;
    }

    /** True when the UUID has an active runtime record. */
    public boolean isRuntimeEntity(UUID entityId) {
        synchronized (lock) {
            return !closed && registry.contains(entityId);
        }
    }

    /** True when the UUID has an active boss runtime record. */
    public boolean isBossRuntime(UUID entityId) {
        synchronized (lock) {
            if (closed) {
                return false;
            }
            MobRuntimeRecord record = registry.find(entityId).orElse(null);
            return record != null && record.boss();
        }
    }

    /**
     * Routes one Nexus mob melee hit through NexusCombat when available.
     *
     * @return true when the Paper adapter must cancel the original event
     */
    public boolean routeMobAttack(UUID mobEntityId, UUID targetId, double baseDamage) {
        if (mobEntityId == null || targetId == null || mobEntityId.equals(targetId)) {
            return false;
        }
        synchronized (lock) {
            if (closed || !registry.contains(mobEntityId)) {
                return false;
            }
        }
        return combat.routeAttack(mobEntityId, targetId, baseDamage);
    }

    /** Immutable snapshot of all active runtime records ordered by entity UUID. */
    public List<MobRuntimeSnapshot> runtimeMobs() {
        return registry.snapshots();
    }

    /** Immutable snapshots for one definition ID ordered by entity UUID. */
    public List<MobRuntimeSnapshot> runtimeMobs(String definitionId) {
        return registry.snapshots(definitionId);
    }

    /** Snapshot for one entity UUID. */
    public Optional<MobRuntimeSnapshot> runtimeMob(UUID entityId) {
        return registry.snapshot(entityId);
    }

    /**
     * Disables the runtime, completes pending operations, clears the registry
     * and removes every runtime-owned entity and boss bar. Idempotent.
     */
    @Override
    public void close() {
        List<MobRuntimeRecord> records;
        List<PendingSpawn> spawns;
        List<PendingDespawn> despawns;
        synchronized (lock) {
            if (closed) {
                return;
            }
            closed = true;
            registry.close();
            records = registry.drainAll();
            for (MobRuntimeRecord record : records) {
                record.markRemoved();
            }
            spawns = new ArrayList<>(pendingSpawns);
            pendingSpawns.clear();
            despawns = new ArrayList<>(pendingDespawns);
            pendingDespawns.clear();
            for (PendingSpawn spawn : spawns) {
                spawn.settled = true;
            }
            for (PendingDespawn despawn : despawns) {
                despawn.settled = true;
            }
        }
        skills.close();
        combat.close();
        for (PendingSpawn spawn : spawns) {
            spawn.future.complete(
                    MobSpawnResult.failed(spawn.definitionId, "NexusMobs is disabled"));
        }
        for (PendingDespawn despawn : despawns) {
            despawn.future.complete(new MobDespawnResult(
                    MobDespawnResult.Status.FAILED, despawn.entityId, "NexusMobs is disabled"));
        }
        runPlatform(platform::removeAllBossBars, "remove all boss bars");
        Set<UUID> cleaned = new HashSet<>();
        for (MobRuntimeRecord record : records) {
            UUID entityId = record.entityId();
            MobIdentity identity = record.identity();
            cleaned.add(entityId);
            runPlatform(() -> platform.removeBossBar(entityId), "remove boss bar");
            runPlatform(() -> platform.cleanupEntity(entityId, identity), "cleanup entity");
        }
        for (PendingDespawn despawn : despawns) {
            UUID entityId = despawn.entityId;
            if (!cleaned.add(entityId)) {
                continue;
            }
            MobIdentity identity = despawn.identity;
            runPlatform(() -> platform.removeBossBar(entityId), "remove boss bar");
            runPlatform(() -> platform.cleanupEntity(entityId, identity), "cleanup entity");
        }
    }

    private String precheckLimitsLocked(MobSpawnRequest request, MobDefinition definition) {
        int total = registry.size();
        int perDefinition = registry.countByDefinition(definition.id());
        int perWorld = registry.countByWorld(request.world());
        for (PendingSpawn pending : pendingSpawns) {
            total++;
            if (pending.definition.id().equals(definition.id())) {
                perDefinition++;
            }
            if (pending.request.world().equals(request.world())) {
                perWorld++;
            }
        }
        if (total >= limits.maxActiveMobs()) {
            return "Active mob limit reached (maximum " + limits.maxActiveMobs() + ")";
        }
        if (perDefinition >= limits.maxActivePerDefinition()) {
            return "Active mob limit for definition '" + definition.id()
                    + "' reached (maximum " + limits.maxActivePerDefinition() + ")";
        }
        if (perWorld >= limits.maxActivePerWorld()) {
            return "Active mob limit for world '" + request.world()
                    + "' reached (maximum " + limits.maxActivePerWorld() + ")";
        }
        return null;
    }

    private MobRuntimeRecord removeRecordLocked(UUID entityId) {
        MobRuntimeRecord record = registry.remove(entityId).orElse(null);
        if (record != null) {
            record.markRemoved();
        }
        return record;
    }

    private int pendingOperationCountLocked() {
        return pendingSpawns.size() + pendingDespawns.size();
    }

    private boolean isRegistered(UUID entityId) {
        synchronized (lock) {
            return !closed && registry.contains(entityId);
        }
    }

    private static String registrationFailureReason(MobRuntimeRegistry.Registration registration) {
        return switch (registration) {
            case DUPLICATE_ENTITY -> "Entity UUID is already registered";
            case DUPLICATE_INSTANCE -> "Runtime instance UUID is already registered";
            case LIMIT_TOTAL -> "Active mob limit reached";
            case LIMIT_DEFINITION -> "Active mob limit for definition reached";
            case LIMIT_WORLD -> "Active mob limit for world reached";
            case CLOSED -> "NexusMobs runtime is closed";
            case REGISTERED -> "";
        };
    }

    private SkillLocation skillLocation(MobSpawnRequest request) {
        return new SkillLocation(
                request.world(), request.x(), request.y(), request.z(),
                request.yaw(), request.pitch());
    }

    private void runPlatform(Runnable action, String description) {
        try {
            action.run();
        } catch (RuntimeException error) {
            logger.log(Level.FINE, "NexusMobs failed to " + description, error);
        }
    }

    private static String nonBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String message(Throwable error) {
        String text = error.getMessage();
        return text == null || text.isBlank() ? error.getClass().getSimpleName() : text;
    }

    private final class PendingSpawn {
        private final String definitionId;
        private final MobDefinition definition;
        private final MobIdentity identity;
        private final MobSpawnRequest request;
        private final CompletableFuture<MobSpawnResult> future = new CompletableFuture<>();
        private boolean settled;

        private PendingSpawn(
                String definitionId,
                MobDefinition definition,
                MobIdentity identity,
                MobSpawnRequest request) {
            this.definitionId = definitionId;
            this.definition = definition;
            this.identity = identity;
            this.request = request;
        }
    }

    private final class PendingDespawn {
        private final UUID entityId;
        private final MobIdentity identity;
        private final CompletableFuture<MobDespawnResult> future = new CompletableFuture<>();
        private boolean settled;

        private PendingDespawn(UUID entityId, MobIdentity identity) {
            this.entityId = entityId;
            this.identity = identity;
        }
    }
}
