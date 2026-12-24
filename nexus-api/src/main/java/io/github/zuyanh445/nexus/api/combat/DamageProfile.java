package io.github.zuyanh445.nexus.api.combat;

import java.util.Collections;
import java.util.Comparator;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Immutable target combat profile.
 *
 * <p>{@code armor} is a non-negative flat reduction in damage points applied
 * during NEXUS_CUSTOM calculation after multiplicative modifiers and before
 * resistance. Resistance values are fractions in {@code [0, 1]}: a value of
 * {@code 0.25} reduces damage by 25%. TRUE damage cannot have a resistance
 * entry and bypasses all Nexus mitigation. All numbers must be finite and
 * bounded; maps are copied defensively.</p>
 *
 * @param id lowercase namespaced profile ID
 * @param armor non-negative finite flat armor value
 * @param resistances per-damage-type resistance fractions in {@code [0, 1]}
 * @param limits global and per-type damage caps
 * @param critical profile critical-strike configuration; never null and disabled by default
 */
public record DamageProfile(
        String id,
        double armor,
        Map<DamageType, Double> resistances,
        DamageLimits limits,
        CriticalStrike critical) {

    /** Built-in default profile ID. */
    public static final String DEFAULT_ID = DamageRequest.DEFAULT_PROFILE_ID;
    /** Maximum allowed armor value. */
    public static final double MAX_ARMOR = DamageRequest.MAX_BASE_AMOUNT;

    private static final Pattern PROFILE_ID =
            Pattern.compile("[a-z][a-z0-9_.-]{0,63}:[a-z][a-z0-9_./-]{0,127}");

    /** Built-in profile with no armor, no resistances and default caps. */
    public static final DamageProfile DEFAULT =
            new DamageProfile(DEFAULT_ID, 0.0, Map.of(), DamageLimits.defaults());

    public DamageProfile {
        Objects.requireNonNull(id, "id");
        if (!PROFILE_ID.matcher(id).matches()) {
            throw new IllegalArgumentException(
                    "profile id must be a lowercase namespaced ID: '" + id + "'");
        }
        if (!Double.isFinite(armor) || armor < 0.0 || armor > MAX_ARMOR) {
            throw new IllegalArgumentException(
                    "armor must be finite and between 0 and " + MAX_ARMOR);
        }
        Objects.requireNonNull(resistances, "resistances");
        Map<DamageType, Double> copy = new TreeMap<>(Comparator.comparing(DamageType::id));
        for (Map.Entry<DamageType, Double> entry : resistances.entrySet()) {
            DamageType type = Objects.requireNonNull(entry.getKey(), "resistance damage type");
            if (type.isTrueDamage()) {
                throw new IllegalArgumentException("TRUE damage cannot have a resistance entry");
            }
            Double value = entry.getValue();
            if (value == null || !Double.isFinite(value) || value < 0.0 || value > 1.0) {
                throw new IllegalArgumentException(
                        "resistance for '" + type.id() + "' must be finite and between 0 and 1");
            }
            copy.put(type, value);
        }
        resistances = Collections.unmodifiableMap(copy);
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(critical, "critical");
    }

    /** Creates a profile with critical strikes disabled (pre-critical constructor contract). */
    public DamageProfile(
            String id,
            double armor,
            Map<DamageType, Double> resistances,
            DamageLimits limits) {
        this(id, armor, resistances, limits, CriticalStrike.DISABLED);
    }

    /** Returns the resistance fraction for a damage type, or 0 when none is configured. */
    public double resistance(DamageType type) {
        Objects.requireNonNull(type, "type");
        return resistances.getOrDefault(type, 0.0);
    }
}
