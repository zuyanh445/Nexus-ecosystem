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
 * @param status calculation status
 * @param requestedAmount base damage from the request
 * @param afterAdditive amount after the additive stage
 * @param afterMultiplicative amount after the multiplicative stage
 * @param afterMitigation amount after the mitigation stage
 * @param finalAmount amount after configured caps
 * @param trace ordered modifier trace
 * @param reason rejection reason, or empty for a calculated result
 */
public record DamageCalculation(
        Status status,
        double requestedAmount,
        double afterAdditive,
        double afterMultiplicative,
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
                Status.REJECTED, safeRequested, 0.0, 0.0, 0.0, 0.0, List.of(), reason);
    }

    private static void requireFiniteNonNegative(String name, double value) {
        if (!Double.isFinite(value) || value < 0.0) {
            throw new IllegalArgumentException(name + " must be finite and non-negative");
        }
    }
}
