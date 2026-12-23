package io.github.zuyanh445.nexus.api.combat;

import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Immutable modifier definition with a bounded, deterministic pipeline order.
 *
 * <p>Modifiers are ordered by ascending {@code priority}, then operation class
 * ({@code ADDITIVE} before {@code MULTIPLICATIVE} before {@code MITIGATION}),
 * then ascending namespaced {@code id}. The same order is used for evaluation
 * and for the immutable trace in {@link DamageCalculation}.</p>
 *
 * <p>Values are validated against the operation's range when evaluated:
 * additive values are flat damage in {@code [-1_000_000, 1_000_000]};
 * multiplicative values are percentage changes in {@code [-100, 100]} where
 * the factor is {@code 1 + value / 100}; mitigation values are fractions in
 * {@code [0, 1]} where the factor is {@code 1 - value}. A modifier with a
 * {@link Scope#SOURCE}, {@link Scope#TARGET} or {@link Scope#DAMAGE_TYPE} scope
 * must carry a matching scope key. A GLOBAL modifier must not carry a key.</p>
 *
 * @param id stable namespaced modifier ID
 * @param priority ordering priority; lower values are evaluated first
 * @param scope explicit applicability scope
 * @param scopeKey UUID string for SOURCE/TARGET, damage type ID for
 *     DAMAGE_TYPE, or null for GLOBAL
 * @param operation arithmetic operation
 * @param value value evaluator; must be non-null and return a finite bounded
 *     value
 */
public record DamageModifier(
        String id,
        int priority,
        Scope scope,
        String scopeKey,
        Operation operation,
        ModifierValue value) {

    /** Arithmetic operation applied by a modifier. */
    public enum Operation {
        /** Flat damage added to the base amount. */
        ADDITIVE,
        /** Percentage change; factor is {@code 1 + value / 100}. */
        MULTIPLICATIVE,
        /** Fractional reduction; factor is {@code 1 - value}. */
        MITIGATION
    }

    /** Explicit applicability scope. */
    public enum Scope {
        /** Applies to every request. */
        GLOBAL,
        /** Applies when the request source actor or entity UUID matches the scope key. */
        SOURCE,
        /** Applies when the target UUID matches the scope key. */
        TARGET,
        /** Applies when the damage type ID matches the scope key. */
        DAMAGE_TYPE
    }

    /** Maximum absolute additive value. */
    public static final double MAX_ADDITIVE_VALUE = DamageRequest.MAX_BASE_AMOUNT;
    /** Minimum multiplicative percentage change. */
    public static final double MIN_MULTIPLICATIVE_PERCENT = -100.0;
    /** Maximum multiplicative percentage change. */
    public static final double MAX_MULTIPLICATIVE_PERCENT = 100.0;

    private static final Pattern NAMESPACED_ID =
            Pattern.compile("[a-z][a-z0-9_.-]{0,63}:[a-z][a-z0-9_./-]{0,127}");

    public DamageModifier {
        Objects.requireNonNull(id, "id");
        if (!NAMESPACED_ID.matcher(id).matches()) {
            throw new IllegalArgumentException(
                    "modifier id must be a lowercase namespaced ID: '" + id + "'");
        }
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(value, "value");
        if (scope == Scope.GLOBAL) {
            if (scopeKey != null) {
                throw new IllegalArgumentException("GLOBAL modifier must not define a scope key");
            }
        } else if (scopeKey == null || scopeKey.isBlank()) {
            throw new IllegalArgumentException(scope + " modifier requires a scope key");
        } else if (scope == Scope.SOURCE || scope == Scope.TARGET) {
            validateUuidScopeKey(scope, scopeKey);
        } else if (scope == Scope.DAMAGE_TYPE) {
            try {
                new DamageType(scopeKey);
            } catch (IllegalArgumentException error) {
                throw new IllegalArgumentException(
                        "DAMAGE_TYPE modifier scope key is not a valid damage type ID: '" + scopeKey + "'",
                        error);
            }
        }
    }

    /**
     * Creates a modifier with a constant value. The value is validated
     * immediately against the operation bounds.
     */
    public DamageModifier(
            String id,
            int priority,
            Scope scope,
            String scopeKey,
            Operation operation,
            double value) {
        this(id, priority, scope, scopeKey, operation, constant(operation, value));
    }

    /** Creates a GLOBAL modifier with a constant value. */
    public static DamageModifier global(String id, int priority, Operation operation, double value) {
        return new DamageModifier(id, priority, Scope.GLOBAL, null, operation, value);
    }

    /** Creates a SOURCE-scoped modifier with a constant value. */
    public static DamageModifier source(
            String id, int priority, UUID sourceId, Operation operation, double value) {
        Objects.requireNonNull(sourceId, "sourceId");
        return new DamageModifier(id, priority, Scope.SOURCE, sourceId.toString(), operation, value);
    }

    /** Creates a TARGET-scoped modifier with a constant value. */
    public static DamageModifier target(
            String id, int priority, UUID targetId, Operation operation, double value) {
        Objects.requireNonNull(targetId, "targetId");
        return new DamageModifier(id, priority, Scope.TARGET, targetId.toString(), operation, value);
    }

    /** Creates a DAMAGE_TYPE-scoped modifier with a constant value. */
    public static DamageModifier damageType(
            String id, int priority, DamageType damageType, Operation operation, double value) {
        Objects.requireNonNull(damageType, "damageType");
        return new DamageModifier(
                id, priority, Scope.DAMAGE_TYPE, damageType.id(), operation, value);
    }

    /**
     * Validates a modifier value against the operation bounds.
     *
     * @throws IllegalArgumentException if the value is NaN, infinite or out of
     *     range for the operation
     */
    public static void validateValue(Operation operation, double value) {
        Objects.requireNonNull(operation, "operation");
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("modifier value must be finite");
        }
        switch (operation) {
            case ADDITIVE -> {
                if (Math.abs(value) > MAX_ADDITIVE_VALUE) {
                    throw new IllegalArgumentException(
                            "additive modifier value must be within ±" + MAX_ADDITIVE_VALUE);
                }
            }
            case MULTIPLICATIVE -> {
                if (value < MIN_MULTIPLICATIVE_PERCENT || value > MAX_MULTIPLICATIVE_PERCENT) {
                    throw new IllegalArgumentException(
                            "multiplicative modifier value must be between "
                                    + MIN_MULTIPLICATIVE_PERCENT + " and "
                                    + MAX_MULTIPLICATIVE_PERCENT + " percent");
                }
            }
            case MITIGATION -> {
                if (value < 0.0 || value > 1.0) {
                    throw new IllegalArgumentException(
                            "mitigation modifier value must be between 0 and 1");
                }
            }
            default -> throw new IllegalArgumentException("unsupported modifier operation: " + operation);
        }
    }

    private static ModifierValue constant(Operation operation, double value) {
        validateValue(operation, value);
        return request -> value;
    }

    private static void validateUuidScopeKey(Scope scope, String scopeKey) {
        UUID parsed;
        try {
            parsed = UUID.fromString(scopeKey);
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException(
                    scope + " modifier scope key must be a UUID string: '" + scopeKey + "'", error);
        }
        if (!parsed.toString().equals(scopeKey)) {
            throw new IllegalArgumentException(
                    scope + " modifier scope key must use canonical UUID form: '" + scopeKey + "'");
        }
    }
}
