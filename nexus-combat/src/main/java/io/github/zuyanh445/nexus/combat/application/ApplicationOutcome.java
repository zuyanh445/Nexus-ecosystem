package io.github.zuyanh445.nexus.combat.application;

import io.github.zuyanh445.nexus.api.combat.DamageResult;
import java.util.Objects;

/**
 * Paper-free result returned by a target adapter for one application attempt.
 *
 * @param status application status
 * @param eventAdjustedAmount observed event final damage, or null
 * @param observedHealthDelta measured health delta, or null
 * @param reason cancellation, rejection or failure reason; empty for APPLIED
 */
public record ApplicationOutcome(
        DamageResult.Status status,
        Double eventAdjustedAmount,
        Double observedHealthDelta,
        String reason) {

    public ApplicationOutcome {
        Objects.requireNonNull(status, "status");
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

    public static ApplicationOutcome applied(Double eventAdjustedAmount, Double observedHealthDelta) {
        return new ApplicationOutcome(
                DamageResult.Status.APPLIED, eventAdjustedAmount, observedHealthDelta, "");
    }

    public static ApplicationOutcome cancelled(Double observedHealthDelta, String reason) {
        return new ApplicationOutcome(
                DamageResult.Status.CANCELLED, null, observedHealthDelta, reason);
    }

    public static ApplicationOutcome targetUnavailable(String reason) {
        return new ApplicationOutcome(
                DamageResult.Status.TARGET_UNAVAILABLE, null, null, reason);
    }

    public static ApplicationOutcome failed(String reason) {
        return new ApplicationOutcome(DamageResult.Status.FAILED, null, null, reason);
    }

    /** Failure that preserves an observed health delta when the event outcome is ambiguous. */
    public static ApplicationOutcome failed(String reason, Double observedHealthDelta) {
        return new ApplicationOutcome(
                DamageResult.Status.FAILED, null, observedHealthDelta, reason);
    }
}
