package io.github.zuyanh445.nexus.api.combat;

import java.util.Collections;
import java.util.Comparator;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Immutable per-profile damage caps.
 *
 * <p>{@code maxDamage} is the global cap for the profile. Optional
 * {@code typeCaps} entries apply additional per-damage-type caps. Every cap
 * must be finite and in {@code [0, 1_000_000]}. The effective cap is the
 * smallest applicable cap; caps never increase damage. Caps apply in every
 * mitigation mode, including TRUE damage.</p>
 *
 * @param maxDamage global cap for the profile
 * @param typeCaps optional per-damage-type caps
 */
public record DamageLimits(double maxDamage, Map<DamageType, Double> typeCaps) {

    /** Maximum allowed cap value. */
    public static final double MAX_CAP = DamageRequest.MAX_BASE_AMOUNT;

    public DamageLimits {
        if (!Double.isFinite(maxDamage) || maxDamage < 0.0 || maxDamage > MAX_CAP) {
            throw new IllegalArgumentException(
                    "maxDamage must be finite and between 0 and " + MAX_CAP);
        }
        Objects.requireNonNull(typeCaps, "typeCaps");
        Map<DamageType, Double> copy = new TreeMap<>(Comparator.comparing(DamageType::id));
        for (Map.Entry<DamageType, Double> entry : typeCaps.entrySet()) {
            DamageType type = Objects.requireNonNull(entry.getKey(), "typeCaps damage type");
            Double cap = entry.getValue();
            if (cap == null || !Double.isFinite(cap) || cap < 0.0 || cap > MAX_CAP) {
                throw new IllegalArgumentException(
                        "type cap for '" + type.id() + "' must be finite and between 0 and " + MAX_CAP);
            }
            copy.put(type, cap);
        }
        typeCaps = Collections.unmodifiableMap(copy);
    }

    /** Default limits: cap at the hard maximum with no per-type caps. */
    public static DamageLimits defaults() {
        return new DamageLimits(MAX_CAP, Map.of());
    }

    /** Returns the effective cap for a damage type. */
    public double capFor(DamageType type) {
        Objects.requireNonNull(type, "type");
        double cap = maxDamage;
        Double typeCap = typeCaps.get(type);
        if (typeCap != null && typeCap < cap) {
            cap = typeCap;
        }
        return cap;
    }
}
