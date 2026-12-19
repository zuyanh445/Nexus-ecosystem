package io.github.zuyanh445.nexus.api.combat;

import java.util.Objects;
import java.util.regex.Pattern;

/** Declarative, bounded modifier. Ordering is ascending priority then ID. */
public record DamageModifier(
        String id,
        int priority,
        Scope scope,
        Operation operation,
        double value,
        String stackingGroup,
        StackingPolicy stackingPolicy) {

    private static final Pattern ID =
            Pattern.compile("[a-z][a-z0-9_.-]{0,63}:[a-z][a-z0-9_./-]{0,127}");

    public enum Scope { GLOBAL, SOURCE, TARGET }
    public enum Operation { ADDITIVE, MULTIPLICATIVE, MITIGATION }
    public enum StackingPolicy { STACK, EXCLUSIVE }

    public DamageModifier {
        if (id == null || !ID.matcher(id).matches()) {
            throw new IllegalArgumentException("modifier id must be a namespaced ID");
        }
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(stackingPolicy, "stackingPolicy");
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("modifier value must be finite");
        }
        switch (operation) {
            case ADDITIVE -> {
                if (Math.abs(value) > DamageRequest.MAX_BASE_AMOUNT) {
                    throw new IllegalArgumentException("additive modifier is out of bounds");
                }
            }
            case MULTIPLICATIVE -> {
                if (value < 0.0 || value > 100.0) {
                    throw new IllegalArgumentException("multiplicative modifier must be between 0 and 100");
                }
            }
            case MITIGATION -> {
                if (value < 0.0 || value > 1.0) {
                    throw new IllegalArgumentException("mitigation modifier must be between 0 and 1");
                }
            }
        }
        stackingGroup = stackingGroup == null || stackingGroup.isBlank() ? id : stackingGroup;
        if (!ID.matcher(stackingGroup).matches()) {
            throw new IllegalArgumentException("stackingGroup must be a namespaced ID");
        }
    }
}
