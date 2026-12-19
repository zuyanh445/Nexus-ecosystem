package io.github.zuyanh445.nexus.api.combat;

import java.util.List;
import java.util.Objects;

/** Immutable output of the pure calculation pipeline. */
public record DamageCalculation(
        Status status,
        double requestedAmount,
        double afterAdditive,
        double afterMultiplicative,
        double afterMitigation,
        double finalAmount,
        boolean critical,
        List<String> trace,
        String reason) {

    public enum Status { CALCULATED, REJECTED }

    public DamageCalculation {
        Objects.requireNonNull(status, "status");
        trace = List.copyOf(Objects.requireNonNull(trace, "trace"));
        reason = reason == null ? "" : reason;
    }

    public boolean valid() {
        return status == Status.CALCULATED;
    }
}
