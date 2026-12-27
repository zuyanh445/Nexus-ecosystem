package io.github.zuyanh445.nexus.api.combat;

import java.util.List;
import java.util.Objects;

/**
 * Immutable output of the pure calculation pipeline.
 *
 * <p>Amounts are always finite and non-negative. For a rejected calculation
 * the requested base amount is preserved where available, all stage amounts
 * are 0 and {@code reason} explains the rejection. For a calculated result
 * {@code finalAmount} equals {@code afterMitigation} after profile global and
 * per-type caps; it is still only a calculated value, not a promise that the
 * target loses that much health.</p>
 *
 * <p>The stage order is: requested base, {@code afterAdditive},
 * {@code afterMultiplicative}, {@code afterCritical}, then target mitigation
 * and penetration into {@code afterMitigation}, then caps into
 * {@code finalAmount}. {@code critical} records the critical-stage decision
 * and deterministic roll. {@code effectiveArmor} and
 * {@code effectiveResistance} are the target profile mitigation values left
 * after penetration; they are 0 when the mode or damage type does not apply
 * Nexus profile mitigation. The modifier {@code trace} remains the ordered
 * list of evaluated modifiers; the critical and penetration diagnostics are
 * carried by the dedicated immutable fields.</p>
 *
 * @param status calculation status
 * @param requestedAmount base damage from the request
 * @param afterAdditive amount after the additive stage
 * @param afterMultiplicative amount after the multiplicative stage
 * @param afterCritical amount after the critical-strike stage
 * @param critical critical-strike stage diagnostic outcome
 * @param effectiveArmor profile armor applied after penetration
 * @param effectiveResistance profile resistance fraction applied after penetration
 * @param afterMitigation amount after mitigation and penetration
 * @param finalAmount amount after configured caps
 * @param trace ordered modifier trace
 * @param reason rejection reason, or empty for a calculated result
 */
public record DamageCalculation(
        Status status,
        double requestedAmount,
        double afterAdditive,
        double afterMultiplicative,
        double afterCritical,
        CriticalStrikeResult critical,
        double effectiveArmor,
        double effectiveResistance,
        double afterMitigation,
        double finalAmount,
        List<DamageTraceEntry> trace,
        String reason) {

    /** Calculation status. */
    public enum Status {
        /** Calculation completed successfully. */
        CALCULATED,
        /** Request, profile, damage type or modifier evaluation was rejected. */
        REJECTED
    }

    public DamageCalculation {
        Objects.requireNonNull(status, "status");
        requireFiniteNonNegative("requestedAmount", requestedAmount);
        requireFiniteNonNegative("afterAdditive", afterAdditive);
        requireFiniteNonNegative("afterMultiplicative", afterMultiplicative);
        requireFiniteNonNegative("afterCritical", afterCritical);
        Objects.requireNonNull(critical, "critical");
        requireFiniteNonNegative("effectiveArmor", effectiveArmor);
        if (effectiveArmor > DamageProfile.MAX_ARMOR) {
            throw new IllegalArgumentException(
                    "effectiveArmor must not exceed " + DamageProfile.MAX_ARMOR);
        }
        if (!Double.isFinite(effectiveResistance)
                || effectiveResistance < 0.0
                || effectiveResistance > 1.0) {
            throw new IllegalArgumentException("effectiveResistance must be finite and between 0 and 1");
        }
        requireFiniteNonNegative("afterMitigation", afterMitigation);
        requireFiniteNonNegative("finalAmount", finalAmount);
        Objects.requireNonNull(trace, "trace");
        trace = List.copyOf(trace);
        reason = reason == null ? "" : reason;
        if (status == Status.CALCULATED && !reason.isEmpty()) {
            throw new IllegalArgumentException("calculated result must not include a rejection reason");
        }
        if (status == Status.REJECTED && reason.isBlank()) {
            throw new IllegalArgumentException("rejected calculation requires a reason");
        }
    }

    /**
     * Creates a calculation with the pre-critical constructor contract:
     * critical disabled, identity critical stage and no profile mitigation
     * applied.
     */
    public DamageCalculation(
            Status status,
            double requestedAmount,
            double afterAdditive,
            double afterMultiplicative,
            double afterMitigation,
            double finalAmount,
            List<DamageTraceEntry> trace,
            String reason) {
        this(status, requestedAmount, afterAdditive, afterMultiplicative,
                afterMultiplicative, CriticalStrikeResult.disabled(), 0.0, 0.0,
                afterMitigation, finalAmount, trace, reason);
    }

    /** Returns true when this calculation completed successfully. */
    public boolean valid() {
        return status == Status.CALCULATED;
    }

    /** Creates a rejected calculation that preserves the requested base amount. */
    public static DamageCalculation rejected(double requestedAmount, String reason) {
        double safeRequested = Double.isFinite(requestedAmount) && requestedAmount >= 0.0
                ? Math.min(requestedAmount, DamageRequest.MAX_BASE_AMOUNT)
                : 0.0;
        return new DamageCalculation(
                Status.REJECTED, safeRequested, 0.0, 0.0, 0.0,
                CriticalStrikeResult.disabled(), 0.0, 0.0, 0.0, 0.0, List.of(), reason);
    }

    private static void requireFiniteNonNegative(String name, double value) {
        if (!Double.isFinite(value) || value < 0.0) {
            throw new IllegalArgumentException(name + " must be finite and non-negative");
        }
    }
}
