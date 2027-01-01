package io.github.zuyanh445.nexus.mobs.runtime;

import io.github.zuyanh445.nexus.api.mobs.BossPhase;
import io.github.zuyanh445.nexus.api.mobs.BossStateSnapshot;
import io.github.zuyanh445.nexus.api.mobs.BossTransitionResult;
import io.github.zuyanh445.nexus.api.mobs.MobDefinition;
import io.github.zuyanh445.nexus.api.mobs.MobRuntimeSnapshot;
import io.github.zuyanh445.nexus.mobs.boss.BossStateMachine;
import java.util.Objects;
import java.util.UUID;

/**
 * Transient runtime state for one spawned NexusMobs entity.
 *
 * <p>Holds the immutable definition snapshot captured at spawn time, the
 * entity UUID, the stable {@link MobIdentity}, world name for cap accounting
 * and an optional deterministic boss state machine. A successful definition
 * reload does not mutate records that are already active. Boss evaluation is
 * synchronized and delegates to the existing {@link BossStateMachine}; the
 * machine allows at most one transition, so repeated or recursive evaluation
 * cannot transition twice.</p>
 */
public final class MobRuntimeRecord {

    private final UUID entityId;
    private final MobIdentity identity;
    private final MobDefinition definition;
    private final String worldName;
    private final BossStateMachine bossMachine;
    private final Object bossLock = new Object();
    private BossPhase phase;
    private boolean removed;

    public MobRuntimeRecord(
            UUID entityId,
            MobIdentity identity,
            MobDefinition definition,
            String worldName) {
        this.entityId = Objects.requireNonNull(entityId, "entityId");
        this.identity = Objects.requireNonNull(identity, "identity");
        this.definition = Objects.requireNonNull(definition, "definition");
        this.worldName = Objects.requireNonNull(worldName, "worldName");
        if (worldName.isBlank()) {
            throw new IllegalArgumentException("worldName must not be blank");
        }
        if (definition.boss() != null) {
            this.bossMachine = new BossStateMachine(definition.boss());
            this.phase = BossPhase.PHASE_1;
        } else {
            this.bossMachine = null;
            this.phase = null;
        }
    }

    /** Entity UUID of the spawned mob. */
    public UUID entityId() {
        return entityId;
    }

    /** Stable identity stored in PDC and used for runtime records. */
    public MobIdentity identity() {
        return identity;
    }

    /** Immutable definition snapshot captured at spawn time. */
    public MobDefinition definition() {
        return definition;
    }

    /** World name used for per-world runtime cap accounting. */
    public String worldName() {
        return worldName;
    }

    /** True when the definition has a boss configuration. */
    public boolean boss() {
        return bossMachine != null;
    }

    /** Current boss phase, or null for a non-boss mob. */
    public BossPhase phase() {
        synchronized (bossLock) {
            return phase;
        }
    }

    /** Marks this runtime record as removed from the active registry. */
    public void markRemoved() {
        synchronized (bossLock) {
            removed = true;
        }
    }

    /** True when this runtime record was removed from the active registry. */
    public boolean isRemoved() {
        synchronized (bossLock) {
            return removed;
        }
    }

    /**
     * Evaluates one immutable boss snapshot.
     *
     * @return the transition evaluation, or empty for a non-boss mob
     */
    public java.util.Optional<BossTransitionResult> evaluateBoss(
            double healthRatio, long tick, boolean active, boolean removed) {
        if (bossMachine == null) {
            return java.util.Optional.empty();
        }
        synchronized (bossLock) {
            boolean effectiveRemoved = removed || this.removed;
            BossTransitionResult result = bossMachine.evaluate(
                    new BossStateSnapshot(healthRatio, tick, active && !effectiveRemoved, effectiveRemoved));
            if (result.transitioned()) {
                phase = result.currentPhase();
            }
            return java.util.Optional.of(result);
        }
    }

    /** Immutable public snapshot of this runtime record. */
    public MobRuntimeSnapshot snapshot() {
        return new MobRuntimeSnapshot(
                entityId, identity.instanceId(), identity.definitionId(), phase());
    }
}
