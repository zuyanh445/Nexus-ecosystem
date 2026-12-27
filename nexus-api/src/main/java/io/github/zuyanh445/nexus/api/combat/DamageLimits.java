package io.github.zuyanh445.nexus.api.combat;

import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Immutable per-profile damage bounds (upper caps and lower bounds).
 *
 * <p>{@code maxDamage} is the global upper cap for the profile and
 * {@code minDamage} is the global lower bound (default {@code 0.0}).
 * Optional {@code typeCaps} entries apply additional per-damage-type upper
 * caps; the effective cap is the smallest applicable cap. Optional
 * {@code typeMinimums} entries apply additional per-damage-type lower bounds;
 * the effective lower bound is the largest applicable lower bound. Every
 * bound must be finite and in {@code [0, 1_000_000]}. A lower bound must not
 * exceed the effective upper cap for the same damage type: the global
 * {@code minDamage} must be at most {@code maxDamage}, and for every type
 * present in {@code typeCaps} or {@code typeMinimums} the effective lower
 * bound must be at most the effective cap. Invalid combinations are rejected
 * at construction.</p>
 *
 * <p>Bounds are applied after mitigation and penetration and before the
 * immutable calculation result is produced. Bounds apply in every mitigation
 * mode, including TRUE damage, but they are calculation-stage values only:
 * they never bypass a pre-application veto, target unavailability or Paper
 * cancellation. With the default lower bound of {@code 0.0}, behaviour is
 * identical to upper caps alone and zero damage remains possible.</p>
 *
 * @param maxDamage global upper cap for the profile
 * @param typeCaps optional per-damage-type upper caps
 * @param minDamage global lower bound for the profile
 * @param typeMinimums optional per-damage-type lower bounds
 */
public record DamageLimits(
        double maxDamage,
        Map<DamageType, Double> typeCaps,
        double minDamage,
        Map<DamageType, Double> typeMinimums) {

    /** Maximum allowed bound value. */
    public static final double MAX_CAP = DamageRequest.MAX_BASE_AMOUNT;
    /** Default global lower bound; leaves damage unchanged. */
    public static final double DEFAULT_MIN_DAMAGE = 0.0;

    public DamageLimits {
        requireBound("maxDamage", maxDamage);
        Objects.requireNonNull(typeCaps, "typeCaps");
        Map<DamageType, Double> capCopy = new TreeMap<>(Comparator.comparing(DamageType::id));
        for (Map.Entry<DamageType, Double> entry : typeCaps.entrySet()) {
            DamageType type = Objects.requireNonNull(entry.getKey(), "typeCaps damage type");
            Double cap = entry.getValue();
            if (cap == null || !Double.isFinite(cap) || cap < 0.0 || cap > MAX_CAP) {
                throw new IllegalArgumentException(
                        "type cap for '" + type.id() + "' must be finite and between 0 and " + MAX_CAP);
            }
            capCopy.put(type, cap);
        }
        typeCaps = Collections.unmodifiableMap(capCopy);

        requireBound("minDamage", minDamage);
        Objects.requireNonNull(typeMinimums, "typeMinimums");
        Map<DamageType, Double> minimumCopy = new TreeMap<>(Comparator.comparing(DamageType::id));
        for (Map.Entry<DamageType, Double> entry : typeMinimums.entrySet()) {
            DamageType type = Objects.requireNonNull(entry.getKey(), "typeMinimums damage type");
            Double minimum = entry.getValue();
            if (minimum == null || !Double.isFinite(minimum) || minimum < 0.0 || minimum > MAX_CAP) {
                throw new IllegalArgumentException(
                        "type minimum for '" + type.id() + "' must be finite and between 0 and "
                                + MAX_CAP);
            }
            minimumCopy.put(type, minimum);
        }
        typeMinimums = Collections.unmodifiableMap(minimumCopy);

        if (minDamage > maxDamage) {
            throw new IllegalArgumentException(
                    "minDamage (" + minDamage + ") must not exceed maxDamage (" + maxDamage + ")");
        }
        Set<DamageType> constrainedTypes = new HashSet<>(typeCaps.keySet());
        constrainedTypes.addAll(typeMinimums.keySet());
        for (DamageType type : constrainedTypes) {
            double lower = Math.max(minDamage, typeMinimums.getOrDefault(type, 0.0));
            double upper = Math.min(maxDamage, typeCaps.getOrDefault(type, MAX_CAP));
            if (lower > upper) {
                throw new IllegalArgumentException(
                        "effective lower bound for '" + type.id() + "' (" + lower
                                + ") must not exceed effective cap (" + upper + ")");
            }
        }
    }

    /**
     * Creates limits with the pre-lower-bound constructor contract: global and
     * per-type upper caps only, with lower bounds equal to {@code 0.0}.
     */
    public DamageLimits(double maxDamage, Map<DamageType, Double> typeCaps) {
        this(maxDamage, typeCaps, DEFAULT_MIN_DAMAGE, Map.of());
    }

    /** Default limits: upper cap at the hard maximum and lower bound zero. */
    public static DamageLimits defaults() {
        return new DamageLimits(MAX_CAP, Map.of(), DEFAULT_MIN_DAMAGE, Map.of());
    }

    /** Returns the effective upper cap for a damage type. */
    public double capFor(DamageType type) {
        Objects.requireNonNull(type, "type");
        double cap = maxDamage;
        Double typeCap = typeCaps.get(type);
        if (typeCap != null && typeCap < cap) {
            cap = typeCap;
        }
        return cap;
    }

    /** Returns the effective lower bound for a damage type. */
    public double minimumFor(DamageType type) {
        Objects.requireNonNull(type, "type");
        double minimum = minDamage;
        Double typeMinimum = typeMinimums.get(type);
        if (typeMinimum != null && typeMinimum > minimum) {
            minimum = typeMinimum;
        }
        return minimum;
    }

    private static void requireBound(String name, double value) {
        if (!Double.isFinite(value) || value < 0.0 || value > MAX_CAP) {
            throw new IllegalArgumentException(
                    name + " must be finite and between 0 and " + MAX_CAP);
        }
    }
}
