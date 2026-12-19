package io.github.zuyanh445.nexus.api.combat;

import java.util.Objects;

/** Immutable result of a Paper damage application. */
public record DamageResult(
        Status status,
        DamageCalculation calculation,
        Double eventAdjustedAmount,
        double observedHealthDelta,
        String reason) {

    public enum Status { APPLIED, CANCELLED, INVALID, TARGET_UNAVAILABLE, REJECTED, FAILED }

    public DamageResult {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(calculation, "calculation");
        if (eventAdjustedAmount != null
                && (!Double.isFinite(eventAdjustedAmount) || eventAdjustedAmount < 0.0)) {
            throw new IllegalArgumentException("eventAdjustedAmount must be finite and non-negative");
        }
        if (!Double.isFinite(observedHealthDelta) || observedHealthDelta < 0.0) {
            throw new IllegalArgumentException("observedHealthDelta must be finite and non-negative");
        }
        reason = reason == null ? "" : reason;
    }
}
