package io.github.zuyanh445.nexus.api.combat;

import io.github.zuyanh445.nexus.api.ServiceKey;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Public Paper-free NexusCombat service.
 *
 * <p>Calculation is pure and safe from any thread. Application is asynchronous;
 * it resolves identifiers and mutates entities on the Paper server thread.
 * Callers must never block that thread waiting for the returned future.</p>
 */
public interface CombatApi {
    ServiceKey<CombatApi> SERVICE_KEY = ServiceKey.of("nexus", "combat", CombatApi.class);

    /** Calculates from immutable request/profile/modifier snapshots without touching Paper. */
    DamageCalculation calculate(DamageRequest request);

    /** Applies a calculated request asynchronously through Paper's damage event pipeline. */
    CompletableFuture<DamageResult> apply(DamageRequest request);

    /** Immutable snapshot of active profiles, keyed by namespaced profile ID. */
    Map<String, DamageProfile> profiles();

    /** Immutable snapshot of supported built-in and registered custom damage types. */
    List<DamageType> damageTypes();

    /** Registers a custom damage type; duplicate IDs are rejected. */
    CombatRegistration registerDamageType(DamageType type);

    /** Registers a bounded modifier; duplicate IDs are rejected. */
    CombatRegistration registerModifier(DamageModifier modifier);

    /** Reloads profiles asynchronously. Invalid input preserves the last-known-good snapshot. */
    CompletableFuture<ProfileReloadResult> reloadProfiles();
}
