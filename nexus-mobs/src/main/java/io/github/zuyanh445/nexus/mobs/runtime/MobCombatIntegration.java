package io.github.zuyanh445.nexus.mobs.runtime;

import io.github.zuyanh445.nexus.api.NexusApi;
import io.github.zuyanh445.nexus.api.combat.CombatApi;
import io.github.zuyanh445.nexus.api.combat.DamageMitigationMode;
import io.github.zuyanh445.nexus.api.combat.DamageRequest;
import io.github.zuyanh445.nexus.api.combat.DamageResult;
import io.github.zuyanh445.nexus.api.combat.DamageType;
import io.github.zuyanh445.nexus.api.combat.Penetration;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Optional NexusCombat integration through the public {@link CombatApi}.
 *
 * <p>NexusMobs does not calculate or apply damage itself. When NexusCombat is
 * available, a Nexus-owned mob's melee hit is submitted as one explicit
 * {@link DamageRequest} and the original Paper event is cancelled by the
 * caller, so NexusCombat remains the only damage pipeline. When NexusCombat is
 * absent, the caller leaves the normal vanilla damage event untouched.</p>
 *
 * <p>Schema v1 mob definitions have no combat-profile field and NexusCombat
 * has no per-entity profile binding; requests therefore use the built-in
 * default target profile and the {@code PAPER_VANILLA} mitigation mode. This
 * API gap is reported in the module documentation.</p>
 */
public final class MobCombatIntegration {

    /** Lowercase namespaced source module used in mob damage requests. */
    public static final String SOURCE_MODULE = "nexus:mobs";

    private final NexusApi api;
    private final Logger logger;
    private volatile boolean closed;

    public MobCombatIntegration(NexusApi api, Logger logger) {
        this.api = Objects.requireNonNull(api, "api");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Submits one melee damage request through NexusCombat when available.
     *
     * @return true when NexusCombat accepted a non-immediately-failed request
     *     and the caller must cancel the original Paper damage event; false
     *     when the caller must leave the vanilla damage event unchanged
     */
    public boolean routeAttack(UUID sourceEntityId, UUID targetId, double baseDamage) {
        if (closed) {
            return false;
        }
        if (sourceEntityId == null || targetId == null || sourceEntityId.equals(targetId)) {
            return false;
        }
        if (!Double.isFinite(baseDamage) || baseDamage <= 0.0
                || baseDamage > DamageRequest.MAX_BASE_AMOUNT) {
            return false;
        }
        CombatApi combat;
        try {
            combat = api.services().find(CombatApi.SERVICE_KEY).orElse(null);
        } catch (RuntimeException error) {
            return false;
        }
        if (combat == null) {
            return false;
        }
        DamageRequest request;
        try {
            request = new DamageRequest(
                    UUID.randomUUID(),
                    null,
                    sourceEntityId,
                    SOURCE_MODULE,
                    targetId,
                    DamageType.PHYSICAL,
                    baseDamage,
                    null,
                    Map.of(),
                    DamageMitigationMode.PAPER_VANILLA,
                    Penetration.NONE,
                    null);
        } catch (RuntimeException error) {
            return false;
        }
        CompletableFuture<DamageResult> future;
        try {
            future = combat.apply(request);
        } catch (RuntimeException error) {
            return false;
        }
        if (future == null || future.isCompletedExceptionally()) {
            return false;
        }
        if (future.isDone()) {
            DamageResult immediate;
            try {
                immediate = future.join();
            } catch (RuntimeException error) {
                return false;
            }
            if (immediate == null || immediate.status() == DamageResult.Status.FAILED) {
                return false;
            }
        }
        future.whenComplete((result, error) -> {
            if (closed) {
                return;
            }
            if (error != null) {
                logger.log(Level.FINE,
                        "NexusCombat mob attack application completed exceptionally", error);
            }
        });
        return true;
    }

    /** Disables future attack routing. Idempotent. */
    public void close() {
        closed = true;
    }
}
