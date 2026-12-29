package io.github.zuyanh445.nexus.api.mobs;

import java.util.Optional;

/**
 * Supported equipment slots for mob schema version 1.
 *
 * <p>Slot identifiers are stable lowercase strings. Applying equipment to
 * live entities belongs to the runtime adapter in M2.2-2.</p>
 */
public enum MobEquipmentSlot {

    /** Main hand slot ({@code main-hand}). */
    MAIN_HAND("main-hand"),
    /** Off hand slot ({@code off-hand}). */
    OFF_HAND("off-hand"),
    /** Head slot ({@code head}). */
    HEAD("head"),
    /** Chest slot ({@code chest}). */
    CHEST("chest"),
    /** Legs slot ({@code legs}). */
    LEGS("legs"),
    /** Feet slot ({@code feet}). */
    FEET("feet");

    private final String id;

    MobEquipmentSlot(String id) {
        this.id = id;
    }

    /** Returns the stable lowercase slot identifier. */
    public String id() {
        return id;
    }

    /** Resolves a supported slot by its identifier. */
    public static Optional<MobEquipmentSlot> byId(String id) {
        if (id == null) {
            return Optional.empty();
        }
        for (MobEquipmentSlot slot : values()) {
            if (slot.id.equals(id)) {
                return Optional.of(slot);
            }
        }
        return Optional.empty();
    }
}
