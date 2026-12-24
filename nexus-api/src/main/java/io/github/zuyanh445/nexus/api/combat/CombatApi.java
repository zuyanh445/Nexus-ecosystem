package io.github.zuyanh445.nexus.api.combat;

import io.github.zuyanh445.nexus.api.ServiceKey;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Public Paper-free NexusCombat service.
 *
 * <p>Calculation is pure, deterministic and safe to call from any thread.
 * Application is asynchronous: entity lookup, entity checks and damage
 * application run through Paper's schedulers. Callers must never block the
 * Paper server or entity thread waiting for the returned future.</p>
 *
 * <p>All request, profile, calculation and result values are immutable and
 * contain no live Bukkit or Paper objects. Extensions register through
 * bounded, closeable handles and must be removed during their owner's
 * shutdown.</p>
 */
public interface CombatApi {

    /** Service key under which NexusCombat registers this service. */
    ServiceKey<CombatApi> SERVICE_KEY = ServiceKey.of("nexus", "combat", CombatApi.class);

    /**
     * Elapsed-time acceptance limit in milliseconds for one pre-application
     * decision. This is not a timeout and cannot interrupt or stop an
     * interceptor. Interceptors run synchronously on the {@code apply} caller
     * thread; the engine checks elapsed time before and after each interceptor
     * returns and fails closed with a {@code FAILED} result when the limit is
     * exceeded, so the adapter is never called. A handler that blocks keeps
     * the caller thread blocked until it returns.
     */
    long PRE_APPLICATION_DECISION_ELAPSED_LIMIT_MILLIS = 50L;

    /**
     * Calculates damage without touching Paper.
     *
     * <p>The calculation uses an immutable snapshot of the active damage type,
     * modifier and profile registries. Invalid or unsupported input returns a
     * rejected {@link DamageCalculation}; modifier failures and invalid
     * modifier output also return a rejected calculation and never propagate
     * invalid arithmetic. Configured critical strikes use a deterministic roll
     * derived from the immutable request, so identical requests and snapshots
     * produce identical results. Penetration reduces only profile armor and
     * resistance during {@link DamageMitigationMode#NEXUS_CUSTOM} calculation.
     * Critical calculation runs after additive and multiplicative modifiers
     * and before mitigation, penetration and caps.</p>
     *
     * <p>Publishes an immutable {@link DamageCalculationEvent} synchronously on
     * the caller's thread when the engine is running.</p>
     *
     * @throws NullPointerException if {@code request} is null
     */
    DamageCalculation calculate(DamageRequest request);

    /**
     * Applies damage asynchronously through Paper's damage event pipeline.
     *
     * <p>The returned future completes with a {@link DamageResult} for all
     * domain outcomes, including validation failure, unavailable targets,
     * Paper event cancellation, pending capacity exhaustion and plugin
     * shutdown. The future completes exceptionally with
     * {@link IllegalStateException} only when the engine is disabled or a
     * modifier tries to submit recursive damage.</p>
     *
     * <p>Publishes a {@link DamageCalculationEvent} and a
     * {@link DamageAppliedEvent} as described in the module documentation.
     * Application uses Paper's normal damage path, so vanilla armor, potion
     * effects, invulnerability and other listeners may still change or cancel
     * the result.</p>
     *
     * <p>After a valid calculation, registered
     * {@link PreApplicationInterceptor}s are evaluated once, synchronously on
     * the calling thread, before any target adapter call. A veto completes
     * the future with {@link DamageResult.Status#VETOED} and a reason naming
     * the vetoing interceptor; no Paper damage is dispatched. Interceptors
     * are synchronous callbacks on the caller thread and must return quickly;
     * the elapsed-time limit is only checked after a handler returns and is
     * not a hard timeout. A handler that blocks or never returns keeps the
     * calling thread blocked. An interceptor exception, null decision or
     * decision that exceeds
     * {@link #PRE_APPLICATION_DECISION_ELAPSED_LIMIT_MILLIS} completes with
     * {@link DamageResult.Status#FAILED} and no damage. Veto and interceptor
     * failure are distinct from Paper event cancellation, which remains
     * {@link DamageResult.Status#CANCELLED}.</p>
     *
     * @throws NullPointerException if {@code request} is null
     */
    CompletableFuture<DamageResult> apply(DamageRequest request);

    /**
     * Returns an immutable snapshot of supported built-in and registered
     * custom damage types in stable order.
     */
    List<DamageType> damageTypes();

    /**
     * Returns an immutable snapshot of active profiles keyed by profile ID.
     * The built-in {@code nexus:default} profile is always included.
     */
    Map<String, DamageProfile> profiles();

    /**
     * Looks up an active profile by ID.
     *
     * @return the immutable profile, or empty when the ID is null or unknown
     */
    Optional<DamageProfile> profile(String id);

    /**
     * Registers a custom damage type.
     *
     * <p>Built-in IDs and already registered IDs are rejected. Registration
     * fails after the engine closes or when the type limit is reached.</p>
     *
     * @return a closeable handle that removes only this registration
     * @throws NullPointerException if {@code type} is null
     * @throws IllegalStateException if the engine is closed, the ID is a
     *     duplicate, or the registration limit is reached
     */
    CombatRegistration registerDamageType(DamageType type);

    /**
     * Registers a bounded modifier.
     *
     * <p>Duplicate modifier IDs, ambiguous scopes, invalid values,
     * registrations after close and registrations beyond the modifier limit
     * are rejected. The handle removes only this registration.</p>
     *
     * @return a closeable handle that removes only this registration
     * @throws NullPointerException if {@code modifier} is null
     * @throws IllegalArgumentException if the modifier references an
     *     unregistered damage type scope
     * @throws IllegalStateException if the engine is closed, the ID is a
     *     duplicate, or the registration limit is reached
     */
    CombatRegistration registerModifier(DamageModifier modifier);

    /**
     * Registers a bounded pre-application interceptor.
     *
     * <p>Interceptors are ordered by ascending priority, then ascending
     * namespaced ID. For each application request that produces a valid
     * calculation in a supported mitigation mode, interceptors are evaluated
     * once on the {@code apply} caller thread before any target adapter call.
     * The first veto stops evaluation and returns a {@code VETOED} result;
     * later interceptors are not called. An interceptor exception, null
     * decision or elapsed time over the decision elapsed-time limit fails
     * closed with a {@code FAILED} result. Interceptors run without holding
     * engine locks and must not block, sleep, wait or perform Paper entity
     * work off-thread; the elapsed-time limit cannot interrupt a blocked
     * handler.</p>
     *
     * <p>Duplicate IDs, registrations after close and registrations beyond the
     * interceptor limit are rejected. The handle removes only this
     * registration.</p>
     *
     * @return a closeable handle that removes only this registration
     * @throws NullPointerException if {@code interceptor} is null
     * @throws IllegalStateException if the engine is closed, the ID is a
     *     duplicate, or the registration limit is reached
     */
    CombatRegistration registerPreApplicationInterceptor(PreApplicationInterceptor interceptor);

    /**
     * Reloads combat profiles asynchronously from the profiles directory.
     *
     * <p>Profiles are parsed and validated on a bounded background executor.
     * A successful reload publishes a new immutable snapshot atomically. A
     * failed reload keeps the last-known-good snapshot and reports errors.</p>
     *
     * @return a future completed with the reload outcome, or completed
     *     exceptionally with {@link IllegalStateException} when the engine is
     *     disabled or not started, or with
     *     {@link java.util.concurrent.RejectedExecutionException} when the
     *     reload queue is full
     */
    CompletableFuture<ProfileReloadResult> reloadProfiles();
}
