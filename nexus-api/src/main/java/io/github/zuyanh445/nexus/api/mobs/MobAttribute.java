package io.github.zuyanh445.nexus.api.mobs;

import java.util.Optional;

/**
 * Supported vanilla mob attributes for mob schema version 1.
 *
 * <p>Every attribute has a stable namespaced ID and an inclusive finite range.
 * Values outside the range are rejected; the loader never clamps authored
 * values. Applying attributes to live entities belongs to the runtime adapter
 * in M2.2-2.</p>
 */
public enum MobAttribute {

    /** Maximum health in health points; inclusive range {@code [1, 1024]}. */
    MAX_HEALTH("minecraft:max_health", 1.0, 1024.0),
    /** Movement speed; inclusive range {@code [0, 10]}. */
    MOVEMENT_SPEED("minecraft:movement_speed", 0.0, 10.0),
    /** Attack damage in health points; inclusive range {@code [0, 2048]}. */
    ATTACK_DAMAGE("minecraft:attack_damage", 0.0, 2048.0),
    /** Attack speed; inclusive range {@code [0, 1024]}. */
    ATTACK_SPEED("minecraft:attack_speed", 0.0, 1024.0),
    /** Armor points; inclusive range {@code [0, 30]}. */
    ARMOR("minecraft:armor", 0.0, 30.0),
    /** Armor toughness; inclusive range {@code [0, 20]}. */
    ARMOR_TOUGHNESS("minecraft:armor_toughness", 0.0, 20.0),
    /** Knockback resistance fraction; inclusive range {@code [0, 1]}. */
    KNOCKBACK_RESISTANCE("minecraft:knockback_resistance", 0.0, 1.0),
    /** Follow range; inclusive range {@code [0, 2048]}. */
    FOLLOW_RANGE("minecraft:follow_range", 0.0, 2048.0);

    private final String id;
    private final double minValue;
    private final double maxValue;

    MobAttribute(String id, double minValue, double maxValue) {
        this.id = id;
        this.minValue = minValue;
        this.maxValue = maxValue;
    }

    /** Returns the stable namespaced attribute ID. */
    public String id() {
        return id;
    }

    /** Returns the inclusive minimum accepted value. */
    public double minValue() {
        return minValue;
    }

    /** Returns the inclusive maximum accepted value. */
    public double maxValue() {
        return maxValue;
    }

    /** Returns true when the value is finite and inside the inclusive range. */
    public boolean accepts(double value) {
        return Double.isFinite(value) && value >= minValue && value <= maxValue;
    }

    /** Resolves a supported attribute by its namespaced ID. */
    public static Optional<MobAttribute> byId(String id) {
        if (id == null) {
            return Optional.empty();
        }
        for (MobAttribute attribute : values()) {
            if (attribute.id.equals(id)) {
                return Optional.of(attribute);
            }
        }
        return Optional.empty();
    }
}
