package io.github.zuyanh445.nexus.api.combat;

import java.util.Objects;

/**
 * Immutable entry in the ordered modifier trace of a calculation.
 *
 * @param modifierId namespaced modifier ID
 * @param priority modifier priority
 * @param operation modifier operation
 * @param scope modifier scope
 * @param value evaluated value used in the calculation
 */
public record DamageTraceEntry(
        String modifierId,
        int priority,
        DamageModifier.Operation operation,
        DamageModifier.Scope scope,
        double value) {

    public DamageTraceEntry {
        Objects.requireNonNull(modifierId, "modifierId");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(scope, "scope");
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("trace value must be finite");
        }
    }
}
