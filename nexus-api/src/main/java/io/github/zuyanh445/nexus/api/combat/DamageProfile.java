package io.github.zuyanh445.nexus.api.combat;

import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/** Immutable target combat profile. Reduction and resistance values are fractions in [0, 1]. */
public record DamageProfile(
        String id,
        double armorReduction,
        Map<DamageType, Double> resistances,
        double criticalChance,
        double criticalMultiplier,
        double minimumDamage,
        double maximumDamage) {

    private static final Pattern ID =
            Pattern.compile("[a-z][a-z0-9_.-]{0,63}:[a-z][a-z0-9_./-]{0,127}");
    public static final DamageProfile DEFAULT =
            new DamageProfile("nexus:default", 0.0, Map.of(), 0.05, 1.5, 0.0, 1_000_000.0);

    public DamageProfile {
        if (id == null || !ID.matcher(id).matches()) {
            throw new IllegalArgumentException("profile id must be a namespaced ID");
        }
        requireFraction("armorReduction", armorReduction);
        requireFraction("criticalChance", criticalChance);
        if (!Double.isFinite(criticalMultiplier) || criticalMultiplier < 1.0 || criticalMultiplier > 10.0) {
            throw new IllegalArgumentException("criticalMultiplier must be between 1 and 10");
        }
        if (!Double.isFinite(minimumDamage) || minimumDamage < 0.0
                || !Double.isFinite(maximumDamage) || maximumDamage < minimumDamage
                || maximumDamage > DamageRequest.MAX_BASE_AMOUNT) {
            throw new IllegalArgumentException("damage bounds must be finite and 0 <= minimum <= maximum <= "
                    + DamageRequest.MAX_BASE_AMOUNT);
        }
        Objects.requireNonNull(resistances, "resistances");
        resistances.forEach((type, value) -> {
            Objects.requireNonNull(type, "resistance damage type");
            if (type.isTrueDamage()) {
                throw new IllegalArgumentException("TRUE damage cannot have a resistance entry");
            }
            requireFraction("resistance for " + type.id(), value);
        });
        resistances = Map.copyOf(resistances);
    }

    private static void requireFraction(String name, double value) {
        if (!Double.isFinite(value) || value < 0.0 || value > 1.0) {
            throw new IllegalArgumentException(name + " must be between 0 and 1");
        }
    }

    public double resistance(DamageType type) {
        return resistances.getOrDefault(type, 0.0);
    }
}
