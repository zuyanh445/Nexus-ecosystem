package io.github.zuyanh445.nexus.api.combat;

import java.util.Objects;

/**
 * Immutable outcome of a damage application attempt.
 *
 * <p>The result always carries the original request and the calculation that
 * was used. {@code eventAdjustedAmount} is the final damage reported by an
 * observed Paper {@code EntityDamageEvent} after listener modifications and
 * vanilla mitigation when available; it is null when no reliable event value
 * was observed. {@code observedHealthDelta} is the measured health before
 * minus health after the damage call when measurable; it can be zero for
 * absorbed or cancelled damage and is null when measurement was not possible.
 * Calculated damage is never reported as applied damage.</p>
 *
 * @param status explicit application status
 * @param request original immutable request
 * @param calculation calculation used for the attempt
 * @param eventAdjustedAmount observed event final damage, or null
 * @param observedHealthDelta measured health delta, or null
 * @param reason concise cancellation, rejection or failure reason; empty for APPLIED
 */
public record DamageResult(
        Status status,
        DamageRequest request,
        DamageCalculation calculation,
        Double eventAdjustedAmount,
        Double observedHealthDelta,
        String reason) {

    /** Explicit application outcome. */
    public enum Status {
        /** Paper accepted the damage; the target may still have lost less health due to absorption or protection. */
        APPLIED,
        /** Damage was cancelled or declined without health loss. */
        CANCELLED,
        /** Request or calculation validation rejected the application. */
        INVALID,
        /** Target was missing, removed, dead or not damageable. */
        TARGET_UNAVAILABLE,
        /** Scheduling, engine capacity or runtime application failure. */
        FAILED,
        /** A registered Nexus pre-application interceptor vetoed the application before any adapter call. */
        VETOED
    }

    public DamageResult {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(calculation, "calculation");
        if (eventAdjustedAmount != null
                && (!Double.isFinite(eventAdjustedAmount) || eventAdjustedAmount < 0.0)) {
            throw new IllegalArgumentException(
                    "eventAdjustedAmount must be finite and non-negative when present");
        }
        if (observedHealthDelta != null && !Double.isFinite(observedHealthDelta)) {
            throw new IllegalArgumentException("observedHealthDelta must be finite when present");
        }
        reason = reason == null ? "" : reason;
    }

    /** True when the status is {@link Status#APPLIED}. */
    public boolean applied() {
        return status == Status.APPLIED;
    }
}
